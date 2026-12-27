package com.samilososami.photorender;
import android.os.SystemClock;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.Locale;

final class CaptureFlow {
    interface Sink {void live(State state); void saved(int total,boolean depth); void warning(String message); }
    interface Freeze {CaptureFiles.Sample copy()throws Exception;}
    static final class State{
        String status="STARTING", title="Opening the camera", detail="Keep the subject still.", metric="";
        boolean tracked,ready,ar,depth,object; float ax=Float.NaN,ay=Float.NaN;
        CaptureSignal.MapData map;
    }
    final CaptureFiles files; final Sink sink; final boolean object;
    private volatile CaptureSignal.Path path=new CaptureSignal.Path(); private final AtomicInteger pass=new AtomicInteger();
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final AtomicBoolean writing=new AtomicBoolean(); private final AtomicLong requestAt=new AtomicLong();
    volatile boolean automatic=false,closed=false;
    private volatile long lastTime, lastAttempt;
    private volatile CaptureFiles.Sample last;
    CaptureFlow(CaptureFiles f,boolean obj,Sink s){files=f;sink=s;object=obj;}
    void shoot(){if(!closed)requestAt.set(SystemClock.elapsedRealtime());}
    boolean busy(){return writing.get();}
    boolean requested(){return requestAt.get()!=0;}
    void stop(){automatic=false;requestAt.set(0);}
    void beginSource(){stop();pass.incrementAndGet();path=new CaptureSignal.Path();last=null;lastTime=0;lastAttempt=0;}
    void close(){closed=true;stop();io.shutdown();}
    void idle(String status,String title,String detail,boolean ar){
        long req=requestAt.get();
        if(req!=0 && SystemClock.elapsedRealtime()-req>1700 && requestAt.compareAndSet(req,0))sink.warning(title);
        State s=new State();s.status=status;s.title=title;s.detail=detail;s.ar=ar;s.object=object;
        s.map=path.map(null);sink.live(s);
    }
    void frame(boolean ar,boolean depth,float[] pose,float[] aim,float ax,float ay,CaptureSignal signal,Freeze freeze)throws Exception{
        if(closed)return;
        int origin=pass.get();long now=SystemClock.elapsedRealtime();CaptureFiles.Sample prev=last;
        float dist=0, angle=0;
        if(prev!=null&&pose!=null&&prev.pose!=null){dist=CaptureSignal.distance(prev.pose,pose);angle=CaptureSignal.angle(prev.pose,pose);}
        boolean similar=prev!=null&&prev.signal!=null&&signal.difference(prev.signal)<2.1;
        int shared=ar||prev==null?-1:signal.shared(prev.signal);
        float spacing=object?.065f:.17f,range=Float.NaN;
        if(object&&aim!=null&&pose!=null){
            float dx=pose[12]-aim[0],dy=pose[13]-aim[1],dz=pose[14]-aim[2];
            range=(float)Math.sqrt(dx*dx+dy*dy+dz*dz);spacing=(float)Math.max(.035,Math.min(.20,range*.12));
        }
        boolean sameSpace=ar&&prev!=null&&prev.pose!=null;
        boolean duplicate=sameSpace?dist<.012f:similar;
        boolean newLocation=!sameSpace||dist>=spacing||(!object&&dist>=.045f&&angle>=15);
        boolean targetOff=Float.isFinite(ax)&&(ax<.1||ax>.9||ay<.12||ay>.88);
        State s=new State();s.ar=ar;s.object=object;s.tracked=pose!=null;s.depth=depth;
        s.map=path.map(pose);s.ax=ax;s.ay=ay;s.ready=!signal.unusable()&&!duplicate;
        s.status=ar?(depth?"TRACKING / DEPTH":"TRACKING / RGB"):"PHOTO GUIDE";
        if(signal.unusable()){s.title="The camera needs more detail";s.detail="Uncover the lens or aim at a well-lit, textured surface.";}
        else if(signal.soft()){s.title="Find a sharper edge";s.detail="Pause for focus. Blank, shiny or moving surfaces scan poorly.";}
        else if(prev==null){
            s.title=object?"Center your subject":"Start at a room corner";
            s.detail=object?"Frame the whole object. Take the first view from the side.":"Face a textured wall. Keep the floor and a corner in view.";
        }else if(targetOff){
            s.title="Bring the aim point back";s.detail="Keep the same object framed as you move around it.";
        }else if(ar&&object&&range<.42f){
            s.title="Step back a little";s.detail="AR depth often works better from about 0.5 m. Keep the whole subject framed.";
        }else if(ar){
            if(duplicate||!newLocation){s.title=object?"Step sideways":"Move along the wall";
                s.detail=object?"Walk around the object, rather than turning it.":"Step to a new position; include part of the last wall.";}
            else if(object&&Integer.bitCount(s.map.mask)>=13){
                s.title="Add a higher pass";s.detail="Tilt down slightly to capture the top and any missing sides.";
            }else{s.title=automatic?"Next viewpoint ready":"Take the next view";s.detail="Keep about two thirds of the previous view in frame.";}
        }else if(duplicate){s.title="Move to a new viewpoint";s.detail="Standing still adds another copy, not another angle.";}
        else if(shared>=3){s.title="Shared detail found";s.detail="Hold steady, then take the next view.";}
        else{s.title="Keep the last view in sight";s.detail=object?"Take a small step around the object. Aim for two-thirds overlap.":"Move along the wall and keep a corner from the last view visible.";}
        if(ar) {
            if(object&&s.map.hasTarget)s.metric=String.format(Locale.US,"%d / 16 sides · %.1f m to aim",Integer.bitCount(s.map.mask),range);
            else if(!object)s.metric=String.format(Locale.US,"%.1f m path · %d floor cells",s.map.meters,s.map.cells);
            else s.metric="Finding an aim point";
        }else s.metric="Overlap guide · no pose";
        sink.live(s);
        if(writing.get())return;
        long manual=requestAt.get();
        boolean trigger=manual!=0 || (ar&&automatic&&now-lastTime>1050&&now-lastAttempt>450&&newLocation&&!signal.soft()&&!targetOff);
        if(!trigger)return;
        if(manual!=0 && !requestAt.compareAndSet(manual,0))return;
        if(signal.unusable()||duplicate){if(manual!=0)sink.warning(signal.unusable()?"Too dark or too little detail. Try another view.":"Step sideways before taking the next view.");return;}
        if(!writing.compareAndSet(false,true))return;
        lastAttempt=now;
        try{
            CaptureFiles.Sample snap=freeze.copy();
            snap.signal=signal;
            if(closed){writing.set(false);return;}
            io.execute(()->{
                try{
                    int total=files.save(snap); boolean withDepth=snap.depth!=null;
                    // Retain only the last pose and tiny luma image, never a full RGB-D frame.
                    snap.nv21=null;snap.depth=null;snap.confidence=null;snap.points=null;
                    if(origin==pass.get()){last=snap;lastTime=SystemClock.elapsedRealtime();path.add(snap.pose,snap.target);}
                    sink.saved(total,withDepth);
                }catch(Exception e){automatic=false;sink.warning("View not saved. "+explain(e));}
                finally{writing.set(false);}
            });
        }catch(Exception e){writing.set(false);throw e;}
    }
    static String explain(Exception e){String m=e.getMessage();return m==null||m.trim().isEmpty()?"Please try again.":m;}
}
