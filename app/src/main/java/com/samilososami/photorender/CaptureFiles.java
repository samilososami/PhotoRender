package com.samilososami.photorender;

import android.content.Context;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.YuvImage;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.UUID;
import java.util.Set;

/** A JSON sidecar is the frame commit marker. Incomplete writes never become inputs. */
final class CaptureFiles {
    final File scan, frames; long maxIndex=0;int count=0,tracked=0;
    private final Set<String> exclusions;
    private final FrameSources eligible;
    private volatile CaptureAdmission admission;
    CaptureAdmission admission(){return admission;}

    private static final class Ref {
        final long index;final int rotation,w,h;final File file;final boolean manual;final String cameraId;
        Ref(long i,int r,File f,int width,int height,boolean compatible,String camera){index=i;rotation=r;file=f;w=width;h=height;manual=compatible;cameraId=camera;}
    }
    private volatile Ref reference;
    android.graphics.Bitmap referenceImage(){
        Ref ref=reference;if(ref==null)return null;
        android.graphics.BitmapFactory.Options o=new android.graphics.BitmapFactory.Options();
        o.inJustDecodeBounds=true;android.graphics.BitmapFactory.decodeFile(ref.file.getPath(),o);
        o.inJustDecodeBounds=false;o.inSampleSize=1;while(Math.max(o.outWidth,o.outHeight)/o.inSampleSize>420)o.inSampleSize*=2;
        android.graphics.Bitmap bitmap=android.graphics.BitmapFactory.decodeFile(ref.file.getPath(),o);
        if(bitmap!=null&&ref.rotation>0&&ref.rotation%90==0){
            android.graphics.Matrix m=new android.graphics.Matrix();m.postRotate(ref.rotation);
            android.graphics.Bitmap rotated=android.graphics.Bitmap.createBitmap(bitmap,0,0,bitmap.getWidth(),bitmap.getHeight(),m,true);
            if(rotated!=bitmap)bitmap.recycle();return rotated;
        }
        return bitmap;
    }
    /** Compare only the last native manual-camera JPEG, not imports or AR camera modes.
     * Called on the camera analysis worker, and decoded at most once per source. */
    CaptureSignal photoReference(int w,int h,int rotation,String cameraId){
        Ref ref=reference;
        if(ref==null||!CaptureSignal.compatibleReference(ref.manual,ref.w,ref.h,ref.rotation,w,h,rotation)||!CaptureSignal.sameCamera(ref.cameraId,cameraId))return null;
        if((long)w*h>4_000_000L)return null; // bounded allocation; visual reference still works
        android.graphics.Bitmap bitmap=null;
        try{
            android.graphics.BitmapFactory.Options options=new android.graphics.BitmapFactory.Options();
            options.inJustDecodeBounds=true;android.graphics.BitmapFactory.decodeFile(ref.file.getPath(),options);
            if(options.outWidth!=w||options.outHeight!=h)return null;
            options.inJustDecodeBounds=false;
            bitmap=android.graphics.BitmapFactory.decodeFile(ref.file.getPath(),options);
            if(bitmap==null||bitmap.getWidth()!=w||bitmap.getHeight()!=h)return null;
            int[] rgb=new int[CaptureSignal.SW*CaptureSignal.SH];int i=0;
            int step=Math.max(1,Math.min(w,h)/420);
            for(int y=0;y<CaptureSignal.SH;y++)for(int x=0;x<CaptureSignal.SW;x++){
                int xx=Math.min(w-1-step,Math.max(step,(int)((x+.5)*w/CaptureSignal.SW)));
                int yy=Math.min(h-1-step,Math.max(step,(int)((y+.5)*h/CaptureSignal.SH)));
                rgb[i++]=bitmap.getPixel(xx,yy);
            }
            return CaptureSignal.rgbReference(rgb);
        }catch(Exception|OutOfMemoryError ignored){return null;}
        finally{if(bitmap!=null)bitmap.recycle();}
    }
    CaptureFiles(Context context,String path) throws Exception{
        if(path==null)throw new IOException("Missing project.");
        File library=new File(context.getFilesDir(),"scans").getCanonicalFile();
        scan=new File(path).getCanonicalFile();
        if(!library.equals(scan.getParentFile())||!scan.isDirectory())throw new IOException("Not a local scan.");
        frames=new File(scan,"frames").getCanonicalFile();
        if(!scan.equals(frames.getParentFile())||(!frames.isDirectory()&&!frames.mkdir()))
            throw new IOException("Cannot open the local capture folder.");
        exclusions=ProjectStore.exclusions(ProjectStore.read(scan));
        eligible=new FrameSources();
        File[] files=frames.listFiles();if(files==null)throw new IOException("Cannot open saved frame records.");
        // One listing and one shared classification per committed metadata sidecar. The caller
        // runs this whole snapshot off the UI thread; inter-frame interruption is cooperative.
        for(File f:files){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Draft loading cancelled.");
            String name=f.getName();long index;
            try{index=CaptureNames.index(name);}catch(NumberFormatException e){throw new IOException("A saved frame index is too large to append safely.",e);}
            if(index<0)continue;
            maxIndex=Math.max(maxIndex,index);
            if(!name.endsWith(".json"))continue;
            String stem=SelectedFrames.stem(name);
            File jpg=new File(frames,stem+".jpg");if(!jpg.isFile())continue;
            count++;
            boolean included=SelectedFrames.used(f,exclusions);
            ProjectStore.FrameRecord record=ProjectStore.frameRecord(f);
            if(!record.readable)eligible.invalid(included);
            else if(record.tracked)eligible.tracked(record.session,stem,included);
            else if(record.unknownOrigin)eligible.unknownOrigin(included);
            else eligible.photo(included);
            JSONObject m=record.data;
            if(m==null)continue;
            if(record.tracked)tracked++;
            if(reference==null||index>reference.index)
                reference=new Ref(index,m.optInt("displayRotationDegrees",-1),jpg,
                    m.optInt("width",0),m.optInt("height",0),
                    CaptureSignal.manualReference(m.has("source")?m.optString("source"):null,m.optLong("sensorTimestampNs",0),
                        m.has("pose")||m.has("sessionId")||m.has("depthFile"),included),m.optString("cameraId",""));
        }
        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Draft loading cancelled.");
        admission=new CaptureAdmission(eligible);
    }
    static final class Sample{
        int w,h,dw,dh,rotation; long timestamp,depthTimestamp;
        byte[] nv21,depth,confidence; float[] k,dk,pose,target,points;
        String sessionId,depthSource,cameraId; CaptureSignal signal;
    }
    private static JSONArray arr(float[] values)throws Exception{
        JSONArray a=new JSONArray();for(float f:values)a.put((double)f);return a;
    }
    synchronized int save(Sample s)throws Exception{
        if(frames.getUsableSpace()<24_000_000)throw new IOException("Less than 24 MB of storage is free.");
        String id=CaptureNames.next(maxIndex);maxIndex++;
        String tmp="."+id+"-"+UUID.randomUUID();
        File jpg=new File(frames,id+".jpg"),jtmp=new File(frames,tmp+".jpg");
        File dep=new File(frames,id+".depth"),dtmp=new File(frames,tmp+".depth");
        File conf=new File(frames,id+".conf"),ctmp=new File(frames,tmp+".conf");
        File meta=new File(frames,id+".json"),mtmp=new File(frames,tmp+".json");
        if(jpg.exists()||dep.exists()||conf.exists()||meta.exists())throw new IOException("Frame index already exists.");
        boolean committed=false;
        try{
            try(FileOutputStream o=new FileOutputStream(jtmp)){
                if(!new YuvImage(s.nv21,ImageFormat.NV21,s.w,s.h,null).compressToJpeg(new Rect(0,0,s.w,s.h),94,o))
                    throw new IOException("Cannot encode this camera frame.");
            }
            JSONObject j=new JSONObject().put("width",s.w).put("height",s.h)
                .put("sensorTimestampNs",s.timestamp).put("displayRotationDegrees",s.rotation).put("source",s.pose==null?"camera-photo":"camera-tracked");
            if(s.cameraId!=null&&!s.cameraId.isEmpty())j.put("cameraId",s.cameraId);
            if(s.k!=null)j.put("intrinsics",arr(s.k));
            if(s.pose!=null){j.put("pose",arr(s.pose)).put("sessionId",s.sessionId);}
            if(s.target!=null)j.put("target",arr(s.target));
            if(s.points!=null&&s.points.length>0){
                JSONArray all=new JSONArray();
                for(int i=0;i+3<s.points.length;i+=4){JSONArray a=new JSONArray();for(int k=0;k<4;k++)a.put((double)s.points[i+k]);all.put(a);}
                j.put("points",all);
            }
            if(s.depth!=null){j.put("depthFile",dep.getName()).put("depthWidth",s.dw).put("depthHeight",s.dh)
                .put("depthIntrinsics",arr(s.dk)).put("depthSource",s.depthSource).put("depthTimestampNs",s.depthTimestamp);
                Files.write(dtmp.toPath(),s.depth);
                if(s.confidence!=null){j.put("confidenceFile",conf.getName());Files.write(ctmp.toPath(),s.confidence);}}
            Files.write(mtmp.toPath(),j.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            // Same-directory POSIX renames. Move the JSON marker last.
            Files.move(jtmp.toPath(),jpg.toPath(),StandardCopyOption.ATOMIC_MOVE);
            if(s.depth!=null)Files.move(dtmp.toPath(),dep.toPath(),StandardCopyOption.ATOMIC_MOVE);
            if(s.confidence!=null)Files.move(ctmp.toPath(),conf.toPath(),StandardCopyOption.ATOMIC_MOVE);
            Files.move(mtmp.toPath(),meta.toPath(),StandardCopyOption.ATOMIC_MOVE);
            committed=true;
            ProjectStore.captureFrameCommitted(scan);
            reference=new Ref(maxIndex,s.rotation,jpg,s.w,s.h,s.pose==null&&SelectedFrames.used(meta,exclusions),s.cameraId);count++;if(s.pose!=null)tracked++;
            // Reuse the exact project inventory validation for each committed, non-excluded frame.
            if(SelectedFrames.used(meta,exclusions)){
                FrameSources added=ProjectStore.inventory(new File[]{meta});
                admission=CaptureAdmission.append(eligible,added);
            }
            return count;
        }finally{
            jtmp.delete();dtmp.delete();ctmp.delete();mtmp.delete();if(!committed){jpg.delete();dep.delete();conf.delete();}
        }
    }
}
