package com.samilososami.photorender;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/** Frame-domain analysis only. A 2D match is never interpreted as pose or depth. */
final class CaptureSignal {
    static final int SW=80, SH=60;
    final byte[] thumbnail;
    final double brightness, edge, clipped;
    CaptureSignal(ByteBuffer p, int row, int pix, int w, int h) {
        thumbnail = new byte[SW*SH];
        double sum=0, grad=0;
        int clips=0, base=p.position(), step=Math.max(1,Math.min(w,h)/420);
        for(int y=0;y<SH;y++) for(int x=0;x<SW;x++){
            int xx=Math.min(w-1-step,Math.max(step,(int)((x+.5)*w/SW)));
            int yy=Math.min(h-1-step,Math.max(step,(int)((y+.5)*h/SH)));
            int i=base+yy*row+xx*pix, c=p.get(i)&255;
            thumbnail[y*SW+x]=(byte)c;
            sum+=c; if(c<=22 || c>=237) clips++;
            grad+=Math.abs(4*c-(p.get(i-step*pix)&255)-(p.get(i+step*pix)&255)
                -(p.get(i-step*row)&255)-(p.get(i+step*row)&255));
        }
        brightness=sum/(SW*SH); edge=grad/(SW*SH); clipped=(double)clips/(SW*SH);
    }
    /** A decoded JPEG thumbnail has no reliable native high-frequency edge score. */
    private CaptureSignal(byte[] y){
        if(y.length!=SW*SH)throw new IllegalArgumentException("Invalid reference sample");
        thumbnail=y.clone();double sum=0;int clips=0;
        for(byte v:thumbnail){int n=v&255;sum+=n;if(n<=22||n>=237)clips++;}
        brightness=sum/thumbnail.length;edge=Double.NaN;clipped=(double)clips/thumbnail.length;
    }
    static CaptureSignal rgbReference(int[] argb){
        if(argb.length!=SW*SH)throw new IllegalArgumentException("Invalid RGB reference");
        byte[] luma=new byte[argb.length];
        for(int i=0;i<argb.length;i++){
            int p=argb[i],r=(p>>16)&255,g=(p>>8)&255,b=p&255;
            luma[i]=(byte)Math.round(.299*r+.587*g+.114*b);
        }
        return new CaptureSignal(luma);
    }
    static boolean manualReference(String source,long sensorTimestamp,boolean hasTrackingOrDepth,boolean included){
        // Legacy camera captures lack a source tag but have a sensor timestamp, unlike photo imports.
        return included&&sensorTimestamp>0&&!hasTrackingOrDepth&&(source==null||"camera-photo".equals(source));
    }
    static boolean compatibleReference(boolean manualCamera,int oldW,int oldH,int oldRotation,int w,int h,int rotation){
        return manualCamera&&oldW==w&&oldH==h&&oldRotation==rotation&&w>=32&&h>=32;
    }
    static boolean sameCamera(String stored,String live){
        // Old manual-only metadata had no camera identifier. Mode, native dimensions,
        // orientation and tight visual agreement still gate this conservative comparison.
        return stored==null||stored.isEmpty()||stored.equals(live);
    }
    /** JPEG luma may be full or video range, unlike the preview's Y plane.
     * Fit only a small exposure/scale change, and reject a near-repeat only with
     * enough texture and a tightly matching spatial pattern. Not a pose estimate. */
    boolean nearReference(CaptureSignal prior){
        if(prior==null)return false;
        double xx=0,yy=0,xy=0;
        for(int i=0;i<thumbnail.length;i++){
            double a=(prior.thumbnail[i]&255)-prior.brightness,b=(thumbnail[i]&255)-brightness;
            xx+=a*a;yy+=b*b;xy+=a*b;
        }
        int n=thumbnail.length;
        if(xx/n<100||yy/n<100)return false;
        double gain=xy/xx;
        if(gain<.78||gain>1.28||xy/Math.sqrt(xx*yy)<.985)return false;
        double error=0;
        for(int i=0;i<n;i++)error+=Math.abs((thumbnail[i]&255)-brightness-gain*((prior.thumbnail[i]&255)-prior.brightness));
        return error/n<3.6;
    }
    boolean unusable(){ return brightness<27 || (clipped>.985 && edge<2.8); }
    boolean soft(){return edge<6.0;}
    double difference(CaptureSignal other){
        if(other==null) return 1;
        double d=0, bias=brightness-other.brightness;
        for(int i=0;i<thumbnail.length;i++) d+=Math.abs((thumbnail[i]&255)-(other.thumbnail[i]&255)-bias);
        return d/thumbnail.length;
    }
    /** Counts individually distinctive, contrast-normalized matching patches with consistent motion.
     * This conservative feedback is only a hint: foreground parallax can break a 2D translation. */
    int shared(CaptureSignal last){
        if(last==null) return -1;
        int[] dx=new int[48],dy=new int[48]; int n=0;
        for(int y=10;y<=SH-10;y+=10) for(int x=10;x<=SW-10;x+=12){
            int min=255,max=0;
            for(int j=-2;j<=2;j++) for(int k=-2;k<=2;k++){
                int a=last.thumbnail[(y+j)*SW+x+k]&255; min=Math.min(min,a);max=Math.max(max,a);
            }
            if(max-min<28) continue;
            int best=Integer.MAX_VALUE, second=Integer.MAX_VALUE,bx=0,by=0;
            for(int j=-10;j<=10;j+=2) for(int k=-14;k<=14;k+=2){
                int nx=x+k,ny=y+j;if(nx<3||ny<3||nx>=SW-3||ny>=SH-3)continue;
                int cost=0, drift=0;
                for(int v=-2;v<=2;v++) for(int u=-2;u<=2;u++){
                    int delta=(last.thumbnail[(y+v)*SW+x+u]&255)-(thumbnail[(ny+v)*SW+nx+u]&255);
                    drift+=delta;
                }
                drift/=25;
                for(int v=-2;v<=2;v++) for(int u=-2;u<=2;u++)
                    cost+=Math.abs((last.thumbnail[(y+v)*SW+x+u]&255)-(thumbnail[(ny+v)*SW+nx+u]&255)-drift);
                if(cost<best){second=best;best=cost;bx=k;by=j;} else if(cost<second)second=cost;
            }
            if(best<390 && best<.88*second){dx[n]=bx;dy[n++]=by;}
        }
        int group=0;
        for(int i=0;i<n;i++){int count=0; for(int j=0;j<n;j++)
            if(Math.abs(dx[i]-dx[j])<=5 && Math.abs(dy[i]-dy[j])<=5) count++;
            group=Math.max(group,count);}
        return group;
    }

    static float distance(float[] a,float[] b){float dx=a[12]-b[12],dy=a[13]-b[13],dz=a[14]-b[14];return(float)Math.sqrt(dx*dx+dy*dy+dz*dz);}
    static float angle(float[] a,float[] b){return(float)Math.toDegrees(Math.acos(Math.max(-1,Math.min(1,a[8]*b[8]+a[9]*b[9]+a[10]*b[10]))));}
    static float[] scaleK(float[] k,int w,int h,int dw,int dh){
        float sx=(float)dw/w,sy=(float)dh/h;
        return new float[]{k[0]*sx,k[1]*sy,(k[2]+.5f)*sx-.5f,(k[3]+.5f)*sy-.5f};
    }
    static byte[] packNv21(ByteBuffer[] planes,int[] rows,int[] pixels,int w,int h){
        if(w%2!=0||h%2!=0||w<2||h<2)throw new IllegalArgumentException("Unsupported camera image dimensions.");
        byte[] result=new byte[w*h*3/2];
        for(int p=0;p<3;p++){
            ByteBuffer src=planes[p].duplicate();int base=src.position(),pw=p==0?w:w/2,ph=p==0?h:h/2;
            for(int y=0;y<ph;y++){
                int start=base+y*rows[p];
                if(p==0&&pixels[p]==1){src.position(start);src.get(result,y*w,w);continue;}
                int out=p==0?y*w:w*h+y*w+(p==1?1:0), step=p==0?1:2;
                for(int x=0;x<pw;x++)result[out+x*step]=src.get(start+x*pixels[p]);
            }
        }
        return result;
    }

    /** Sample the native depth texture at per-pixel UVs obtained from ARCore. No crop,
     * reflection, rotation or affine mapping is assumed. Out-of-bounds rays are unknown. */
    static byte[] align(ByteBuffer src,int row,int stride,int sourceW,int sourceH,float[] uv){
        return sampleTexture(src,row,stride,sourceW,sourceH,uv,2);
    }
    static byte[] alignConfidence(ByteBuffer src,int row,int stride,int sourceW,int sourceH,float[] uv){
        return sampleTexture(src,row,stride,sourceW,sourceH,uv,1);
    }
    private static byte[] sampleTexture(ByteBuffer src,int row,int stride,int sourceW,int sourceH,float[] uv,int bpp){
        int base=src.position();ByteBuffer data=src.duplicate().order(ByteOrder.nativeOrder());
        byte[] out=new byte[uv.length/2*bpp];
        for(int i=0;i<uv.length;i+=2){
            float u=uv[i],v=uv[i+1];if(!(u>=0&&u<1&&v>=0&&v<1))continue;
            int n=base+(int)(v*sourceH)*row+(int)(u*sourceW)*stride;
            if(bpp==2){int z=data.getShort(n)&65535;out[i]=(byte)z;out[i+1]=(byte)(z>>8);}
            else out[i/2]=data.get(n);
        }
        return out;
    }
    /** Prefer raw measurements only when distributed across the scene, not isolated stripes. */
    static boolean usableRaw(byte[] raw,byte[] conf,int w,int h,boolean object){
        if(raw.length!=2*w*h || conf.length!=w*h)return false;
        int valid=0,center=0,centerTotal=0;int[] cells=new int[12],totals=new int[12];
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            int i=y*w+x,b=(y*3/h)*4+x*4/w;totals[b]++;
            boolean mid=x>=w/4&&x<3*w/4&&y>=h/4&&y<3*h/4;if(mid)centerTotal++;
            int mm=(raw[2*i]&255)|((raw[2*i+1]&255)<<8);
            if(mm<180||mm>9000||(conf[i]&255)<128)continue;
            cells[b]++;valid++;if(mid)center++;
        }
        int spread=0;for(int i=0;i<12;i++)if(totals[i]>0 && cells[i]>=totals[i]*.09)spread++;
        return valid>=w*h*(object?.18:.26) && spread>=(object?6:8) && (!object||center>=centerTotal*.32);
    }
    static void rgbGrid(float[] points,int ow,int oh,int iw,int ih){
        float sx=(float)iw/ow,sy=(float)ih/oh;int k=0;
        for(int y=0;y<oh;y++)for(int x=0;x<ow;x++){
            points[k++]=(x+.5f)*sx-.5f;points[k++]=(y+.5f)*sy-.5f;
        }
    }
    static int sector(float[] p,float[] aim){
        double a=Math.atan2(p[12]-aim[0],p[14]-aim[2]);return(int)Math.floor((a+Math.PI)/(2*Math.PI)*16)%16;
    }
    static final class Path {
        private final ArrayList<float[]> accepted=new ArrayList<>(); private float[] target;
        private int mask=0;private float distanceXZ=0; private final HashSet<Long> cells=new HashSet<>();
        synchronized void add(float[] p,float[] aim){
            if(p==null)return;
            if(!accepted.isEmpty()){float[] prev=accepted.get(accepted.size()-1);distanceXZ+=Math.hypot(p[12]-prev[12],p[14]-prev[14]);}
            accepted.add(p.clone());
            if(target==null&&aim!=null){target=aim.clone();for(float[] old:accepted)mask|=1<<sector(old,target);}
            if(target!=null)mask|=1<<sector(p,target);
            cells.add(((long)Math.floor(p[12]/.35)<<32)^((long)Math.floor(p[14]/.35)&0xffffffffL));
        }
        synchronized MapData map(float[] p){
            int stride=Math.max(1,(accepted.size()+63)/64);int n=(accepted.size()+stride-1)/stride;
            float[] xz=new float[2*n];int i=0;
            for(int k=0;k<accepted.size();k+=stride){float[] a=accepted.get(k);xz[i++]=a[12];xz[i++]=a[14];}
            return new MapData(mask,target!=null&&p!=null?sector(p,target):-1,cells.size(),xz,
                    p==null?null:new float[]{p[12],p[14]},target!=null,distanceXZ);
        }
    }
    static final class MapData{
        final int mask,sector,cells; final float[] path,position; final boolean hasTarget;final float meters;
        MapData(int m,int s,int c,float[] p,float[] now,boolean t,float d){mask=m;sector=s;cells=c;path=p;position=now;hasTarget=t;meters=d;}
    }
    private CaptureSignal(){throw new AssertionError();}
}
