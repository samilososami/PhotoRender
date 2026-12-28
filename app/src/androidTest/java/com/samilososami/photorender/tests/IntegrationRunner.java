package com.samilososami.photorender.tests;
import android.app.Instrumentation;
import android.os.Bundle;
import android.content.Context;
import com.samilososami.photorender.Reconstruction;
import java.io.File;

/** Bench runner in the instrumentation APK only, never registered in release. */
public final class IntegrationRunner extends Instrumentation {
    private Bundle args;
    @Override public void onCreate(Bundle b) { super.onCreate(b); args=b; start(); }
    @Override public void onStart() {
        if ("home-service".equals(args.getString("suite", ""))) { new com.samilososami.photorender.HomeServiceRunner(this,args).run(); return; }
        Bundle out = new Bundle();
        try {
            String id = args.getString("scan", "");
            if (!id.matches("[A-Za-z0-9_-]{1,80}")) throw new IllegalArgumentException("Invalid fixture ID");
            Context c = getTargetContext();
            File scan = new File(new File(c.getFilesDir(),"scans"),id);
            if(!scan.isDirectory()) throw new IllegalArgumentException("Fixture does not exist");
            String q=args.getString("quality","balanced");
            long now=android.os.SystemClock.elapsedRealtime();
            final int cancelAt=Integer.parseInt(args.getString("cancelAt","101"));
            final java.util.concurrent.atomic.AtomicBoolean cancelled=new java.util.concurrent.atomic.AtomicBoolean(false);
            Reconstruction.Progress callback=new Reconstruction.Progress(){
                @Override public void update(int pct,String stage) {
                    Bundle b=new Bundle();b.putString("stream",pct+"% "+stage+"\n");sendStatus(1,b);
                    if(pct>=cancelAt)cancelled.set(true);
                }
                @Override public boolean cancelled(){return cancelled.get();}
            };
            java.lang.reflect.Method method=Reconstruction.class.getDeclaredMethod("run", Context.class, File.class, String.class, Reconstruction.Progress.class, boolean.class, String.class, int.class, boolean.class);
            method.setAccessible(true);
            try {method.invoke(null,c,scan,q,callback,Boolean.parseBoolean(args.getString("neural","true")),args.getString("model","midas"),Integer.parseInt(args.getString("cap","0")),Boolean.parseBoolean(args.getString("refineColor","true")));} catch(java.lang.reflect.InvocationTargetException x){throw x.getCause();}
            out.putString("stream","\nSUCCESS "+(android.os.SystemClock.elapsedRealtime()-now)+"ms\n");
            if(args.getString("expected","success").equals("error"))
                finish(0,out);
            else finish(1,out);
        } catch(Throwable t) {
            out.putString("stream","\nERROR "+t+"\n"+android.util.Log.getStackTraceString(t)+"\n");
            if(args.getString("expected","success").equals("error"))
                finish(1,out);
            else finish(0,out);
        }
    }
}
