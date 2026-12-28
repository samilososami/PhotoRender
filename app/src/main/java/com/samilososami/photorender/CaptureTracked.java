package com.samilososami.photorender;
import android.app.Activity;
import android.content.Context;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.Image;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.os.SystemClock;
import com.google.ar.core.*;
import com.google.ar.core.exceptions.NotYetAvailableException;
import java.nio.*;
import java.util.*;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/** ARCore frames, local anchor origin and direct OES camera background, no display-oriented saved RGB. */
final class CaptureTracked implements GLSurfaceView.Renderer {
    interface Problem {void show(String reason);}
    final GLSurfaceView view; final Session session; final CaptureFlow flow; final boolean depth;
    private final Activity host; private final Problem problem; private final String epoch=UUID.randomUUID().toString();
    private final FloatBuffer quad=buf(-1,-1,1,-1,-1,1,1,1), texcoords=buf(0,0,1,0,0,1,1,1);
    private final float[] corners={-1,-1,1,-1,-1,1,1,1}, uv=new float[8];
    private int program,tex,attribPos,attribUv,sampler,w=1,h=1,lastRotation=-1,sensorOrientation;
    private long checkedAt,checkedStamp,lastIdle;
    private boolean bound=false,uvReady=false;private long lastRawStamp=-1; private volatile boolean active=false,broken=false;
    private Anchor origin; private float[] target; // all numerical positions below are origin-local
    CaptureTracked(Activity activity,Session ses,CaptureFlow f,Problem p){
        host=activity;session=ses;flow=f;problem=p;
        // Prefer useful still-image detail without changing rear lens or losing hardware depth support.
        CameraConfig initial=ses.getCameraConfig(), chosen=initial;
        try{
            CameraConfigFilter filter=new CameraConfigFilter(ses).setFacingDirection(CameraConfig.FacingDirection.BACK);
            double best=1e20;
            for(CameraConfig cc:ses.getSupportedCameraConfigs(filter)){
                if(!cc.getCameraId().equals(initial.getCameraId())||cc.getDepthSensorUsage()!=initial.getDepthSensorUsage()
                    ||cc.getStereoCameraUsage()!=initial.getStereoCameraUsage()||cc.getFpsRange().getUpper()>30)continue;
                int a=cc.getImageSize().getWidth(),b=cc.getImageSize().getHeight();
                double score=Math.abs(Math.log((double)a*b/(1280*960)));
                if(score<best){best=score;chosen=cc;}
            }
            if(chosen!=initial)ses.setCameraConfig(chosen);
        }catch(RuntimeException ignored){}
        Config c=ses.getConfig();
        depth=ses.isDepthModeSupported(Config.DepthMode.AUTOMATIC);
        c.setDepthMode(depth?Config.DepthMode.AUTOMATIC:Config.DepthMode.DISABLED);
        c.setFocusMode(Config.FocusMode.AUTO);
        c.setUpdateMode(Config.UpdateMode.BLOCKING);
        c.setLightEstimationMode(Config.LightEstimationMode.DISABLED);
        ses.configure(c);
        try{
            CameraManager m=(CameraManager)activity.getSystemService(Context.CAMERA_SERVICE);
            Integer rot=m.getCameraCharacteristics(ses.getCameraConfig().getCameraId()).get(CameraCharacteristics.SENSOR_ORIENTATION);
            sensorOrientation=rot==null?0:rot;
        }catch(Exception ignored){}
        view=new GLSurfaceView(activity);
        view.setEGLContextClientVersion(2);view.setPreserveEGLContextOnPause(true);view.setRenderer(this);
        view.setRenderMode(GLSurfaceView.RENDERMODE_CONTINUOUSLY);
    }
    void resume() throws Exception{session.resume();bound=false;uvReady=false;lastRotation=-1;active=true;view.onResume();}
    void pause(){active=false;view.onPause();session.pause();}
    void close(){active=false;if(origin!=null){origin.detach();origin=null;}session.close();}
    private static FloatBuffer buf(float...data){
        FloatBuffer b=ByteBuffer.allocateDirect(data.length*4).order(ByteOrder.nativeOrder()).asFloatBuffer();b.put(data).position(0);return b;
    }
    private static int shader(int kind,String source){
        int shader=GLES20.glCreateShader(kind);GLES20.glShaderSource(shader,source);GLES20.glCompileShader(shader);
        int[] ok={0};GLES20.glGetShaderiv(shader,GLES20.GL_COMPILE_STATUS,ok,0);
        if(ok[0]!=GLES20.GL_TRUE)throw new IllegalStateException("The camera preview shader could not start.");
        return shader;
    }
    @Override public void onSurfaceCreated(GL10 unused,EGLConfig config){
        try{
            int vs=shader(GLES20.GL_VERTEX_SHADER,"attribute vec2 aPos; attribute vec2 aUV; varying vec2 uv; void main(){ uv=aUV;gl_Position=vec4(aPos,0.,1.);}");
            int fs=shader(GLES20.GL_FRAGMENT_SHADER,"#extension GL_OES_EGL_image_external : require\nprecision mediump float;uniform samplerExternalOES img; varying vec2 uv;void main(){gl_FragColor=texture2D(img,uv);}");
            program=GLES20.glCreateProgram();GLES20.glAttachShader(program,vs);GLES20.glAttachShader(program,fs);GLES20.glLinkProgram(program);
            int[] ok={0};GLES20.glGetProgramiv(program,GLES20.GL_LINK_STATUS,ok,0);
            if(ok[0]==0)throw new IllegalStateException("Camera texture is not supported on this GPU.");
            GLES20.glDeleteShader(vs);GLES20.glDeleteShader(fs);
            attribPos=GLES20.glGetAttribLocation(program,"aPos");attribUv=GLES20.glGetAttribLocation(program,"aUV");sampler=GLES20.glGetUniformLocation(program,"img");
            int[] id=new int[1];GLES20.glGenTextures(1,id,0);tex=id[0];GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,tex);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_MIN_FILTER,GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_MAG_FILTER,GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_WRAP_S,GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_WRAP_T,GLES20.GL_CLAMP_TO_EDGE);
            bound=false;uvReady=false;lastRotation=-1;
        }catch(RuntimeException e){fail(e);}
    }
    @Override public void onSurfaceChanged(GL10 unused,int width,int height){w=width;h=height;lastRotation=-1;uvReady=false;GLES20.glViewport(0,0,w,h);}
    private void fail(Exception e){if(!broken){broken=true;flow.stop();android.util.Log.w("PhotoRenderCapture","Tracked camera stopped",e);problem.show(CaptureFlow.explain(e));}}
    @Override public void onDrawFrame(GL10 unused){
        GLES20.glClearColor(.055f,.065f,.067f,1);GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        if(!active||broken)return;
        try{
            boolean first=!bound;if(first){session.setCameraTextureName(tex);bound=true;}
            int rotation=host.getWindowManager().getDefaultDisplay().getRotation();
            boolean changed=rotation!=lastRotation;
            if(changed){session.setDisplayGeometry(rotation,w,h);lastRotation=rotation;}
            Frame frame=session.update();
            if(frame.getTimestamp()==0)return;
            if(!uvReady||first||changed||frame.hasDisplayGeometryChanged()){
                frame.transformCoordinates2d(Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES,corners,Coordinates2d.TEXTURE_NORMALIZED,uv);
                texcoords.position(0);texcoords.put(uv).position(0);uvReady=true;
            }
            GLES20.glUseProgram(program);GLES20.glActiveTexture(GLES20.GL_TEXTURE0);GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,tex);
            GLES20.glUniform1i(sampler,0);
            GLES20.glVertexAttribPointer(attribPos,2,GLES20.GL_FLOAT,false,0,quad);GLES20.glEnableVertexAttribArray(attribPos);
            GLES20.glVertexAttribPointer(attribUv,2,GLES20.GL_FLOAT,false,0,texcoords);GLES20.glEnableVertexAttribArray(attribUv);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP,0,4);
            long now=SystemClock.elapsedRealtime();
            if(frame.getTimestamp()==checkedStamp||(!flow.requested() && now-checkedAt<240))return;
            checkedAt=now;checkedStamp=frame.getTimestamp();Camera camera=frame.getCamera();
            if(camera.getTrackingState()!=TrackingState.TRACKING){
                String why;
                switch(camera.getTrackingFailureReason()){
                    case INSUFFICIENT_LIGHT:why="Add light and avoid dark or reflective surfaces.";break;
                    case EXCESSIVE_MOTION:why="Slow down and hold the phone still for a moment.";break;
                    case INSUFFICIENT_FEATURES:why="Aim at an edge, textured surface or corner.";break;
                    case CAMERA_UNAVAILABLE:why="Close any other app using the camera.";break;
                    default:why="Move the phone slowly sideways over a textured area.";break;
                }
                flow.idle("SEARCHING","Finding camera position",why,true);return;
            }
            Pose cameraWorld=camera.getPose();
            if(origin==null) origin=session.createAnchor(Pose.makeTranslation(cameraWorld.getTranslation()));
            if(origin.getTrackingState()!=TrackingState.TRACKING){
                flow.idle("RELOCALIZING","Finding the original viewpoint","Aim at a surface seen earlier in this pass.",true);return;
            }
            Pose basis=origin.getPose(), inverse=basis.inverse(), local=inverse.compose(cameraWorld);
            float[] mat=new float[16];local.toMatrix(mat,0);
            float[] aim=target, projected=screenAim(camera,basis,aim);
            try(Image rgb=frame.acquireCameraImage()){
                Image tmp=null;
                if(depth)try{tmp=frame.acquireDepthImage16Bits();}catch(NotYetAvailableException ignored){}
                try(Image z=tmp){
                    Image.Plane yp=rgb.getPlanes()[0];
                    CaptureSignal sig=new CaptureSignal(yp.getBuffer(),yp.getRowStride(),yp.getPixelStride(),rgb.getWidth(),rgb.getHeight());
                    flow.frame(true,z!=null,mat,aim,projected[0],projected[1],sig,
                        ()->snapshot(frame,camera,mat,inverse,rgb,z,rotation));
                }
            }catch(NotYetAvailableException e){
                if(now-lastIdle>900){flow.idle("SYNCING","Waiting for a camera frame","Keep moving slowly.",true);lastIdle=now;}
            }
        }catch(Exception e){if(active)fail(e);}
    }
    private float[] screenAim(Camera camera,Pose basis,float[] point){
        float[] out={Float.NaN,Float.NaN};if(point==null)return out;
        float[] v=camera.getDisplayOrientedPose().inverse().transformPoint(basis.transformPoint(point));
        if(v[2]>=-.01f){out[0]=-1;out[1]=-1;return out;}
        float[] proj=new float[16];camera.getProjectionMatrix(proj,0,.03f,40);
        out[0]=.5f+.5f*(proj[0]*v[0]+proj[4]*v[1]+proj[8]*v[2]+proj[12])/(-v[2]);
        out[1]=.5f-.5f*(proj[1]*v[0]+proj[5]*v[1]+proj[9]*v[2]+proj[13])/(-v[2]);
        return out;
    }
    private static final class DepthGrid{
        final int sw,sh,ow,oh;final float[] uv;
        DepthGrid(Frame frame,CaptureFiles.Sample s,Image depth){
            sw=depth.getWidth();sh=depth.getHeight();
            double sc=Math.min(1.,Math.max((double)sw/s.w,(double)sh/s.h));
            ow=Math.max(2,(int)Math.round(s.w*sc));oh=Math.max(2,(int)Math.round(s.h*sc));
            float[] rgbGrid=new float[2*ow*oh];uv=new float[rgbGrid.length];
            CaptureSignal.rgbGrid(rgbGrid,ow,oh,s.w,s.h);
            frame.transformCoordinates2d(Coordinates2d.IMAGE_PIXELS,rgbGrid,Coordinates2d.TEXTURE_NORMALIZED,uv);
        }
        byte[] read(Image image,boolean confidence){
            Image.Plane p=image.getPlanes()[0];
            return confidence?CaptureSignal.alignConfidence(p.getBuffer(),p.getRowStride(),p.getPixelStride(),sw,sh,uv)
                :CaptureSignal.align(p.getBuffer(),p.getRowStride(),p.getPixelStride(),sw,sh,uv);
        }
        void attach(CaptureFiles.Sample s,byte[] data,String source,long stamp){
            s.depth=data;s.depthSource=source;s.depthTimestamp=stamp;s.dw=ow;s.dh=oh;s.dk=CaptureSignal.scaleK(s.k,s.w,s.h,ow,oh);
        }
    }
    private CaptureFiles.Sample snapshot(Frame frame,Camera camera,float[] mat,Pose inverse,Image rgb,Image depthImage,int rotation){
        CaptureFiles.Sample s=new CaptureFiles.Sample();s.w=rgb.getWidth();s.h=rgb.getHeight();s.pose=mat;s.timestamp=rgb.getTimestamp();s.sessionId=epoch;
        s.rotation=(sensorOrientation-rotation*90+360)%360;
        Image.Plane[] p=rgb.getPlanes();
        ByteBuffer[] b=new ByteBuffer[3];int[] row=new int[3],pix=new int[3];
        for(int i=0;i<3;i++){b[i]=p[i].getBuffer();row[i]=p[i].getRowStride();pix[i]=p[i].getPixelStride();}
        s.nv21=CaptureSignal.packNv21(b,row,pix,s.w,s.h);
        CameraIntrinsics ki=camera.getImageIntrinsics();float[] fl=ki.getFocalLength(),pp=ki.getPrincipalPoint();int[] dim=ki.getImageDimensions();
        s.k=CaptureSignal.scaleK(new float[]{fl[0],fl[1],pp[0],pp[1]},dim[0],dim[1],s.w,s.h);
        if(depth){
            DepthGrid grid=null;
            // Do not count a reprojection of a previous raw-depth estimate as a fresh observation.
            try(Image raw=frame.acquireRawDepthImage16Bits(); Image conf=frame.acquireRawDepthConfidenceImage()){
                if(raw.getTimestamp()==frame.getTimestamp() && raw.getTimestamp()!=lastRawStamp &&
                    conf.getTimestamp()==raw.getTimestamp()&&conf.getWidth()==raw.getWidth()&&conf.getHeight()==raw.getHeight()){
                    grid=new DepthGrid(frame,s,raw);byte[] zr=grid.read(raw,false),qc=grid.read(conf,true);
                    if(CaptureSignal.usableRaw(zr,qc,grid.ow,grid.oh,flow.object)){
                        grid.attach(s,zr,"arcore-raw",raw.getTimestamp());s.confidence=qc;lastRawStamp=raw.getTimestamp();
                    }
                }
            }catch(NotYetAvailableException|com.google.ar.core.exceptions.ResourceExhaustedException ignored){}
            if(s.depth==null&&depthImage!=null){
                if(grid==null||grid.sw!=depthImage.getWidth()||grid.sh!=depthImage.getHeight())grid=new DepthGrid(frame,s,depthImage);
                byte[] data=grid.read(depthImage,false);
                int valid=0;for(int i=0;i<data.length;i+=2)if((data[i]|data[i+1])!=0)valid++;
                if(valid>=Math.max(32,grid.ow*grid.oh/160))grid.attach(s,data,"arcore-automatic",depthImage.getTimestamp());
            }
        }
        if(flow.object&&target==null){
            for(HitResult hit:frame.hitTest(w*.5f,h*.5f)){
                Trackable t=hit.getTrackable();
                if(t.getTrackingState()!=TrackingState.TRACKING ||hit.getDistance()<.10f ||hit.getDistance()>3.5f)continue;
                if(t instanceof DepthPoint ||t instanceof Point || (t instanceof Plane&&((Plane)t).isPoseInPolygon(hit.getHitPose()))){
                    target=inverse.transformPoint(hit.getHitPose().getTranslation());break;
                }
            }
        }
        if(target!=null)s.target=target.clone();
        try(PointCloud cloud=frame.acquirePointCloud()){
            FloatBuffer pts=cloud.getPoints();int n=pts.remaining()/4,off=pts.position(),step=Math.max(1,(n+255)/256);
            float[] sampled=new float[4*Math.min(n,256)],in=new float[3],out=new float[3];int j=0;
            for(int i=0;i<n&&j+3<sampled.length;i+=step){int k=off+4*i;float conf=pts.get(k+3);
                if(!Float.isFinite(conf)||conf<.15f)continue;
                in[0]=pts.get(k);in[1]=pts.get(k+1);in[2]=pts.get(k+2);
                inverse.transformPoint(in,0,out,0);
                if(!Float.isFinite(out[0])||!Float.isFinite(out[1])||!Float.isFinite(out[2]))continue;
                sampled[j++]=out[0];sampled[j++]=out[1];sampled[j++]=out[2];sampled[j++]=conf;
            }
            s.points=Arrays.copyOf(sampled,j);
        }catch(RuntimeException ignored){}
        return s;
    }
}
