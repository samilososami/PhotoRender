package com.samilososami.photorender;
import android.content.Context;
import android.util.Size;
import androidx.camera.core.*;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.LifecycleOwner;
import com.google.common.util.concurrent.ListenableFuture;
import java.nio.ByteBuffer;
import java.util.concurrent.*;
import android.os.SystemClock;

/** Non-AR path: CPU images and a conservative photometric overlap hint; never guesses camera poses. */
final class CapturePhotos {
    interface Problem{void show(String message);}
    final PreviewView view;
    private ProcessCameraProvider provider;private Preview preview;private ImageAnalysis analysis;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final CaptureFlow flow;private final int epoch;private int refW=-1,refH=-1,refRotation=-1;private String refCameraId="";private volatile String cameraId="";private volatile boolean closed=false;private long checkedAt;
    @androidx.annotation.OptIn(markerClass=androidx.camera.camera2.interop.ExperimentalCamera2Interop.class)
    CapturePhotos(Context context,LifecycleOwner owner,CaptureFlow f,int sourceEpoch,Problem problem){
        flow=f;epoch=sourceEpoch;view=new PreviewView(context);
        view.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
        view.setScaleType(PreviewView.ScaleType.FILL_CENTER);
        ListenableFuture<ProcessCameraProvider> ready=ProcessCameraProvider.getInstance(context);
        ready.addListener(()->{
            if(closed)return;
            try{
                provider=ready.get(); CameraSelector lens=CameraSelector.DEFAULT_BACK_CAMERA;
                if(!provider.hasCamera(lens))throw new IllegalStateException("No rear camera was found.");
                preview=new Preview.Builder().build();preview.setSurfaceProvider(view.getSurfaceProvider());
                analysis=new ImageAnalysis.Builder().setTargetResolution(new Size(1280,960))
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888).build();
                analysis.setAnalyzer(worker,im->analyze(im,problem));
                Camera camera=provider.bindToLifecycle(owner,lens,preview,analysis);
                cameraId=rearCameraId(camera);
                camera.getCameraInfo().getCameraState().observe(owner,state->{
                    if(!closed&&state.getError()!=null)problem.show("The rear camera is unavailable. Close other camera apps and try again.");
                });
                view.setOnTouchListener((v,e)->{if(e.getAction()==android.view.MotionEvent.ACTION_UP){
                    MeteringPoint pt=view.getMeteringPointFactory().createPoint(e.getX(),e.getY());
                    camera.getCameraControl().startFocusAndMetering(new FocusMeteringAction.Builder(pt).setAutoCancelDuration(3,TimeUnit.SECONDS).build());v.performClick();
                }return true;});
            }catch(Exception e){if(!closed)problem.show(CaptureFlow.explain(e));}
        },ContextCompat.getMainExecutor(context));
    }
    @androidx.camera.camera2.interop.ExperimentalCamera2Interop
    private static String rearCameraId(Camera camera){
        try{return androidx.camera.camera2.interop.Camera2CameraInfo.from(camera.getCameraInfo()).getCameraId();}
        catch(RuntimeException ignored){return "";}
    }
    private void analyze(ImageProxy image,Problem problem){
        try{
            if(closed)return;
            long now=SystemClock.elapsedRealtime();if(!flow.requested()&&now-checkedAt<270)return;checkedAt=now;
            ImageProxy.PlaneProxy[] planes=image.getPlanes();int w=image.getWidth(),h=image.getHeight();
            int rotation=image.getImageInfo().getRotationDegrees();String currentCamera=cameraId==null?"":cameraId;
            if(w!=refW||h!=refH||rotation!=refRotation||!currentCamera.equals(refCameraId)){
                refW=w;refH=h;refRotation=rotation;refCameraId=currentCamera;flow.photoReference(epoch,w,h,rotation,currentCamera);}

            if(closed)return;
            CaptureSignal sig=new CaptureSignal(planes[0].getBuffer(),planes[0].getRowStride(),planes[0].getPixelStride(),w,h);
            flow.frame(false,false,null,null,Float.NaN,Float.NaN,sig,()->{
                CaptureFiles.Sample sample=new CaptureFiles.Sample();sample.w=w;sample.h=h;
                sample.rotation=rotation;sample.cameraId=currentCamera;sample.timestamp=image.getImageInfo().getTimestamp();
                ByteBuffer[] b=new ByteBuffer[3];int[] row=new int[3],pix=new int[3];
                for(int i=0;i<3;i++){b[i]=planes[i].getBuffer();row[i]=planes[i].getRowStride();pix[i]=planes[i].getPixelStride();}
                sample.nv21=CaptureSignal.packNv21(b,row,pix,w,h);return sample;
            });
        }catch(Exception e){if(!closed)problem.show("Cannot read the camera image. "+CaptureFlow.explain(e));}
        finally{image.close();}
    }
    void close(){closed=true;if(analysis!=null)analysis.clearAnalyzer();if(provider!=null&&analysis!=null&&preview!=null)provider.unbind(preview,analysis);worker.shutdown();}
}
