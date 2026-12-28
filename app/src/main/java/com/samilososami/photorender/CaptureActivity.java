package com.samilososami.photorender;
import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;
import androidx.activity.ComponentActivity;
import com.google.ar.core.ArCoreApk;
import com.google.ar.core.Session;
import java.util.Locale;

/** Private offline capture. Only an explicit Finish returns RESULT_OK; Back preserves the draft. */
public final class CaptureActivity extends ComponentActivity implements CaptureFlow.Sink {
    private static final int PAPER=0xfff2efe9,LIME=0xffc9f96b,ASH=0xffaeb9b0,COAL=0xff111615,LINE=0xff3d4841, SEL=0xff29332a;
    private static final int PERM=56;
    private final Handler main=new Handler(Looper.getMainLooper());
    private FrameLayout cameraLayer,glass,root;private LinearLayout footer,referencePanel;private ImageView referencePhoto;private int referenceToken;
    private CaptureInstrument reticle,gauge;private TextView modeLabel,status,counter,headline,hint,metric,finish,auto,shutter,guide;private ProgressBar snapshotProgress;
    private final CaptureStartup startup=new CaptureStartup();private Thread snapshotWorker;private CaptureFlow flow;private CaptureFiles store;private CaptureTracked ar;private CapturePhotos photos;
    private boolean object,resumed=false,prompt=false,checkedDraft=false,installRequested=false,activeAr=false,checking=false,terminal=false;
    private CaptureAutoState.Pause dialogAuto;
    private boolean freshPhotoPreference=false,cameraRequested=false,cameraFault=false,photoNotice=false;private int checkGen;
    private long transientUntil=0,liveTime=0,lastReady=0;private int shownCount;private final CaptureGuidance.Announcer announcer=new CaptureGuidance.Announcer();
    @Override public void onCreate(Bundle b){
        super.onCreate(b);setResult(RESULT_CANCELED);
        getWindow().setStatusBarColor(COAL);getWindow().setNavigationBarColor(COAL);getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        object=!"room".equals(getIntent().getStringExtra("mode"));
        if(b!=null){freshPhotoPreference=b.getBoolean("photos");installRequested=b.getBoolean("install");}
        build();
        getOnBackPressedDispatcher().addCallback(this,new androidx.activity.OnBackPressedCallback(true){
            @Override public void handleOnBackPressed(){leave();}
        });
        String path=getIntent().getStringExtra("scan_dir");
        android.content.Context app=getApplicationContext();
        snapshotWorker=new Thread(()->{
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            try{
                CaptureFiles snapshot=new CaptureFiles(app,path);
                if(Thread.currentThread().isInterrupted())return;
                main.post(()->installSnapshot(snapshot));
            }catch(Exception e){
                if(Thread.currentThread().isInterrupted())return;
                main.post(()->{
                    if(terminal||isFinishing()||isDestroyed()||!startup.loading())return;
                    startup.close();
                    Toast.makeText(this,CaptureFlow.explain(e),Toast.LENGTH_LONG).show();finish();
                });
            }
        },"capture-draft-snapshot");
        snapshotWorker.start();
    }
    private void installSnapshot(CaptureFiles snapshot){
        if(terminal||isFinishing()||isDestroyed()||!startup.install())return;
        store=snapshot;shownCount=store.count;flow=new CaptureFlow(store,object,this);snapshotWorker=null;
        if(snapshotProgress!=null){cameraLayer.removeView(snapshotProgress);snapshotProgress=null;}
        counter.setText(countLabel());status.setText("STARTING");reticle.setVisibility(View.VISIBLE);metric.setText("VIEWPOINT GUIDE");
        headline.setText("Opening the camera");hint.setText("Keep the subject still.");
        for(TextView v:new TextView[]{guide,auto,shutter,finish}){v.setEnabled(true);v.setAlpha(1f);}
        updateFinish();styleAuto();
        if(resumed)begin();
    }
    private void build(){
        root=new FrameLayout(this);root.setBackgroundColor(COAL);setContentView(root);
        LinearLayout content=new LinearLayout(this);content.setOrientation(LinearLayout.VERTICAL);root.addView(content,fill());
        LinearLayout bar=new LinearLayout(this);bar.setGravity(Gravity.CENTER_VERTICAL);bar.setPadding(dp(6),0,dp(9),0);bar.setBackgroundColor(COAL);
        content.addView(bar,row(-1,53));
        TextView back=control("‹","Leave capture",false);back.setTextSize(34);back.setOnClickListener(v->leave());bar.addView(back,row(48,48));
        LinearLayout id=new LinearLayout(this);id.setOrientation(LinearLayout.VERTICAL);id.setGravity(Gravity.CENTER_VERTICAL);
        modeLabel=label(object?"Object capture":"Room capture",21,PAPER,false);modeLabel.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        id.addView(modeLabel);bar.addView(id,new LinearLayout.LayoutParams(0,-1,1));
        guide=control("Guide","Capture help and camera options",false);guide.setTextSize(14);guide.setOnClickListener(v->help());bar.addView(guide,row(64,46));
        View line=new View(this);line.setBackgroundColor(LINE);content.addView(line,new LinearLayout.LayoutParams(-1,1));
        glass=new FrameLayout(this);content.addView(glass,new LinearLayout.LayoutParams(-1,0,1));
        cameraLayer=new FrameLayout(this);cameraLayer.setBackgroundColor(0xff171c19);glass.addView(cameraLayer,fill());
        snapshotProgress=new ProgressBar(this,null,android.R.attr.progressBarStyleSmall);
        snapshotProgress.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(LIME));
        snapshotProgress.setContentDescription("Reading saved views locally");
        cameraLayer.addView(snapshotProgress,new FrameLayout.LayoutParams(dp(42),dp(42),Gravity.CENTER));
        reticle=new CaptureInstrument(this,0,object);reticle.setVisibility(View.INVISIBLE);glass.addView(reticle,fill());
        LinearLayout top=new LinearLayout(this);top.setGravity(Gravity.CENTER_VERTICAL);top.setPadding(dp(12),0,dp(12),0);
        FrameLayout.LayoutParams tl=new FrameLayout.LayoutParams(-1,dp(52),Gravity.TOP);glass.addView(top,tl);
        status=chip("READING DRAFT");top.addView(status);top.addView(new View(this),new LinearLayout.LayoutParams(0,1,1));
        counter=chip("VIEWS  –");top.addView(counter);
        referencePanel=new LinearLayout(this);referencePanel.setOrientation(LinearLayout.VERTICAL);referencePanel.setPadding(dp(4),dp(4),dp(4),dp(4));referencePanel.setBackground(box(0xe6111615,LINE,3));
        referencePanel.setVisibility(View.GONE);referencePanel.setContentDescription("Previous view reference. Tap to close.");referencePanel.setOnClickListener(v->toggleReference());
        referencePhoto=new ImageView(this);referencePhoto.setScaleType(ImageView.ScaleType.FIT_CENTER);referencePhoto.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        referencePanel.addView(referencePhoto,new LinearLayout.LayoutParams(-1,0,1));TextView refCaption=label("LAST VIEW",9,PAPER,true);refCaption.setGravity(Gravity.CENTER);referencePanel.addView(refCaption);
        FrameLayout.LayoutParams rl=new FrameLayout.LayoutParams(dp(96),dp(118),Gravity.BOTTOM|Gravity.START);rl.setMargins(dp(12),0,dp(12),dp(12));glass.addView(referencePanel,rl);
        footer=new LinearLayout(this);footer.setOrientation(LinearLayout.VERTICAL);footer.setBackgroundColor(COAL);
        footer.setPadding(dp(16),dp(10),dp(16),dp(10));content.addView(footer,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout instrument=new LinearLayout(this);instrument.setGravity(Gravity.CENTER_VERTICAL);footer.addView(instrument);
        gauge=new CaptureInstrument(this,1,object);instrument.addView(gauge,row(52,52));
        LinearLayout labels=new LinearLayout(this);labels.setPadding(dp(10),0,0,0);labels.setOrientation(LinearLayout.VERTICAL);
        metric=label("LOCAL DRAFT",10,LIME,true);headline=label("Loading saved views",20,PAPER,false);headline.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        labels.addView(metric);labels.addView(headline);instrument.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
        hint=label("Checking source frames and tracking sessions locally. Back keeps saved source views.",13,ASH,false);hint.setMinLines(2);hint.setPadding(0,dp(3),0,dp(8));footer.addView(hint);
        View rule=new View(this);rule.setBackgroundColor(LINE);footer.addView(rule,new LinearLayout.LayoutParams(-1,1));
        LinearLayout actions=new LinearLayout(this);actions.setGravity(Gravity.CENTER_VERTICAL);actions.setPadding(0,dp(9),0,0);footer.addView(actions);
        auto=control("Auto off","Toggle automatic tracked capture",false);auto.setOnClickListener(v->{
            if(flow==null||prompt||!resumed||terminal||cameraFault)return;
            if(ar==null){toggleReference();return;}
            flow.toggleAuto();styleAuto();
            warning(flow.automatic()?"Auto is on. Step slowly; views save at new positions.":"Auto is off. Tap Capture for each view.");
        });
        shutter=control("Capture","Capture a new viewpoint",true);shutter.setOnClickListener(v->{
            if(flow==null||prompt||!resumed||terminal)return;
            if(flow.busy()){warning("Finishing the previous view.");return;}
            if(cameraFault){
                if(photos!=null){photos.close();photos=null;}
                cameraFault=false;cameraLayer.removeAllViews();begin();return;
            }
            if(ar==null&&photos==null){if(!prompt)begin();return;}
            flow.shoot();v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        });
        finish=control("Finish","Finish capture and review",false);finish.setOnClickListener(v->finishCapture());
        actions.addView(auto,new LinearLayout.LayoutParams(0,dp(48),.82f));
        LinearLayout.LayoutParams cap=new LinearLayout.LayoutParams(0,dp(50),1.25f);cap.setMargins(dp(8),0,dp(8),0);actions.addView(shutter,cap);
        actions.addView(finish,new LinearLayout.LayoutParams(0,dp(48),.82f));
        for(TextView v:new TextView[]{guide,auto,shutter,finish}){v.setEnabled(false);v.setAlpha(.42f);}
        root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or_,ob)->{
            boolean compact=getResources().getConfiguration().orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE && (b-t)<dp(550);
            hint.setMinLines(compact?1:2);
            footer.setPadding(dp(16),dp(compact?2:10),dp(16),dp(compact?4:10));
            gauge.getLayoutParams().height=dp(compact?38:52);gauge.getLayoutParams().width=dp(compact?38:52);
        });
    }
    private static FrameLayout.LayoutParams fill(){return new FrameLayout.LayoutParams(-1,-1);}
    private LinearLayout.LayoutParams row(int w,int h){return new LinearLayout.LayoutParams(w<0?w:dp(w),h<0?h:dp(h));}
    private int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
    private TextView label(String s,int size,int color,boolean mono){
        TextView t=new TextView(this);t.setText(s);t.setTextColor(color);t.setTextSize(TypedValue.COMPLEX_UNIT_SP,size);
        t.setTypeface(Typeface.create(mono?"monospace":"sans-serif",Typeface.NORMAL));if(mono)t.setLetterSpacing(.035f);return t;
    }
    private GradientDrawable box(int bg,int edge,int radius){
        GradientDrawable g=new GradientDrawable();g.setColor(bg);g.setCornerRadius(dp(radius));if(edge!=0)g.setStroke(dp(1),edge);return g;
    }
    private TextView chip(String s){TextView t=label(s,10,PAPER,true);t.setGravity(Gravity.CENTER);t.setPadding(dp(9),dp(6),dp(9),dp(6));t.setBackground(box(0xe5101513,0x77556356,3));return t;}
    private TextView control(String s,String desc,boolean primary){
        TextView v=label(s,15,primary?COAL:PAPER,false);v.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));v.setGravity(Gravity.CENTER);
        v.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);v.setBackground(box(primary?LIME:COAL,primary?0:LINE,5));
        v.setFocusable(true);v.setClickable(true);v.setContentDescription(desc);
        v.setAccessibilityDelegate(new View.AccessibilityDelegate(){@Override public void onInitializeAccessibilityNodeInfo(View host,android.view.accessibility.AccessibilityNodeInfo info){
            super.onInitializeAccessibilityNodeInfo(host,info);info.setClassName("android.widget.Button");
        }});
        android.util.TypedValue selectable=new android.util.TypedValue();getTheme().resolveAttribute(android.R.attr.selectableItemBackground,selectable,true);
        if(selectable.resourceId!=0)v.setForeground(getDrawable(selectable.resourceId));return v;
    }
    private String countLabel(){return String.format(Locale.US,"VIEWS  %02d",shownCount);}
    private void updateFinish(){boolean can=canFinish();finish.setTextColor(can?PAPER:ASH);finish.setAlpha(can?1f:.73f);}
    private boolean canFinish(){return store!=null&&store.admission().possible;}
    private void styleAuto(){
        if(flow==null)return;
        if(ar==null){auto.setText(referencePanel.getVisibility()==View.VISIBLE?"Hide view":"Last view");auto.setContentDescription("Show or hide the previous camera view for overlap");}
        else if(referencePanel.getVisibility()==View.VISIBLE){referencePanel.setVisibility(View.GONE);referenceToken++;auto.setText("Auto off");}
        else {auto.setText(flow.automatic()?"Auto on":"Auto off");auto.setContentDescription(flow.automatic()?"Turn automatic capture off":"Turn automatic capture on");}
        auto.setTextColor(flow.automatic()?LIME:PAPER);auto.setBackground(box(flow.automatic()?SEL:COAL,flow.automatic()?LIME:LINE,5));
    }
    private void toggleReference(){
        if(flow==null||store==null)return;
        if(referencePanel.getVisibility()==View.VISIBLE){referenceToken++;referencePanel.setVisibility(View.GONE);styleAuto();return;}
        if(shownCount==0){warning("Take your first view. You can compare it here as you move.");return;}
        referencePanel.setVisibility(View.VISIBLE);styleAuto();loadReference();
    }
    private void loadReference(){
        final int request=++referenceToken;
        new Thread(()->{
            Bitmap bitmap=store.referenceImage();
            main.post(()->{if(terminal||referenceToken!=request||referencePanel.getVisibility()!=View.VISIBLE){if(bitmap!=null)bitmap.recycle();return;}
                if(bitmap==null){referencePanel.setVisibility(View.GONE);warning("The previous view could not be opened.");styleAuto();return;}
                referencePhoto.setImageBitmap(bitmap);
            });
        },"capture-reference").start();
    }
    @Override protected void onResume(){super.onResume();resumed=true;if(flow!=null&&!isFinishing())begin();}
    @Override protected void onPause(){
        resumed=false;checkGen++;checking=false;dialogAuto=null;if(flow!=null)flow.stop();
        if(ar!=null&&activeAr){try{ar.pause();}catch(RuntimeException ignored){}activeAr=false;}
        super.onPause();
    }
    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);out.putBoolean("photos",freshPhotoPreference);out.putBoolean("install",installRequested);
    }
    @Override protected void onDestroy(){
        terminal=true;startup.close();if(snapshotWorker!=null)snapshotWorker.interrupt();main.removeCallbacksAndMessages(null);if(photos!=null)photos.close();
        if(ar!=null){if(activeAr)try{ar.pause();}catch(Exception ignored){}try{ar.close();}catch(Exception ignored){}}
        if(flow!=null)flow.close();super.onDestroy();
    }
    private void begin(){
        if(!startup.mayBegin(resumed)||flow==null||store==null||terminal||prompt||isFinishing()||checking)return;
        if(!checkedDraft){
            checkedDraft=true;
            if(store.tracked>0){prompt=true;
                new AlertDialog.Builder(this).setTitle("Continue this project?")
                .setMessage("Your "+shownCount+(shownCount==1?" saved view is safe. ":" saved views are safe. ")+"A new tracking pass starts in a separate coordinate system. Before reconstruction, select which separate pass to use. Photos from unrelated tracking origins cannot be joined automatically.")
                .setPositiveButton(canFinish()?"Use saved views":"Keep saved draft",(d,v)->{prompt=false;if(canFinish())finishCapture();else finish();})
                .setNegativeButton("New pass",(d,v)->{prompt=false;begin();})
                .setOnCancelListener(d->{prompt=false;finish();}).show();return;}
        }
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){
            if(cameraRequested){denied();return;}
            cameraRequested=true;requestPermissions(new String[]{Manifest.permission.CAMERA},PERM);return;
        }
        if(ar!=null){if(!activeAr)try{ar.resume();activeAr=true;styleAuto();}catch(Exception e){fallback("Tracked camera unavailable. Using photo guidance.");}return;}
        if(photos!=null)return;
        if(freshPhotoPreference){startPhotos();return;}
        if(installRequested){startAR(false);return;}
        checking=true;final int g=++checkGen;
        try{
            ArCoreApk.getInstance().checkAvailabilityAsync(this,a->main.post(()->{
                if(!resumed||terminal||g!=checkGen)return;checking=false;checkGen++;
                if(a.isSupported()){
                    boolean installed=a==ArCoreApk.Availability.SUPPORTED_INSTALLED;
                    if(installed&&getPreferences(MODE_PRIVATE).getBoolean("arNotice",false)&&store.count==store.tracked){startAR(true);return;}
                    methodPrompt(installed);
                }else{freshPhotoPreference=true;startPhotos();}
            }));
            main.postDelayed(()->{if(g==checkGen&&resumed&&!terminal){checking=false;checkGen++;freshPhotoPreference=true;startPhotos();}},3500);
        }catch(RuntimeException|LinkageError err){checking=false;freshPhotoPreference=true;startPhotos();}
    }
    private void methodPrompt(boolean installed){
        if(!resumed||terminal)return;prompt=true;
        AlertDialog d=new AlertDialog.Builder(this).setTitle(installed?"Tracked capture":"Enable tracked capture?")
            .setMessage((installed?"Track camera positions and use AR depth when available.":"Google Play Services for AR must be installed or updated for tracked capture. Photo guide works without it.")+"\n\nTracked capture is recommended. Photo-only reconstruction is experimental: it may fail or produce a model without reliable scale."
            +(store.count>store.tracked?"\n\nExisting photo-only views do not share tracked positions. Choose a separate source before reconstruction.":"")
            +"\n\nThis application runs on Google Play Services for AR (ARCore), which is provided by Google and governed by the Google Privacy Policy.")
            .setPositiveButton(installed?"Use tracking":"Set up AR",(which,v)->{prompt=false;getPreferences(MODE_PRIVATE).edit().putBoolean("arNotice",true).apply();startAR(true);})
            .setNegativeButton("Photo guide",(which,v)->{prompt=false;photoNotice=true;getPreferences(MODE_PRIVATE).edit().putBoolean("photoNotice",true).apply();freshPhotoPreference=true;startPhotos();})
            .setNeutralButton("Privacy policy",null)
            .setOnCancelListener(which->{prompt=false;freshPhotoPreference=true;startPhotos();}).create();
        d.setOnShowListener(x->d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{
            try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://policies.google.com/privacy")));}catch(Exception ignored){}
        }));d.show();
    }
    private void announce(String message){if(message!=null&&!message.isEmpty()&&resumed&&!terminal)status.announceForAccessibility(message);}
    private static final String PHOTO_LIMIT="Photo-only reconstruction is experimental. It may fail or produce a model without reliable scale.";
    private void pauseDialog(){
        if(checking){checkGen++;checking=false;}
        dialogAuto=flow.pauseForDialog(ar);styleAuto();prompt=true;
    }
    private void returnToCamera(){
        prompt=false;
        CaptureAutoState.Pause paused=dialogAuto;dialogAuto=null;
        if(flow!=null)flow.returnFromDialog(paused,ar,resumed&&activeAr&&!terminal&&!cameraFault&&!isFinishing()&&!isDestroyed());
        styleAuto();begin();
    }
    private void discardDialog(){prompt=false;dialogAuto=null;if(flow!=null)flow.stop();styleAuto();}
    private void photoChoice(Runnable continuation){
        if(prompt||terminal)return;
        pauseDialog();
        boolean mixed=store.tracked>0;
        new AlertDialog.Builder(this).setTitle("Use photo guide?")
            .setMessage(PHOTO_LIMIT+" Tracked capture is recommended when available."
                +(mixed?"\n\nExisting tracked views stay separate. New photos do not share their positions; choose a source before reconstruction.":""))
            .setPositiveButton("Use photo guide",(d,v)->{discardDialog();continuation.run();})
            .setNegativeButton("Stay",(d,v)->returnToCamera())
            .setOnCancelListener(d->returnToCamera()).show();
    }
    private void startAR(boolean mayInstall){
        if(!resumed||terminal)return;Session s=null;
        try{
            ArCoreApk.InstallStatus ready=ArCoreApk.getInstance().requestInstall(this,mayInstall&&!installRequested);
            if(ready==ArCoreApk.InstallStatus.INSTALL_REQUESTED){installRequested=true;return;}
            installRequested=false;flow.beginSource();s=new Session(this);ar=new CaptureTracked(this,s,flow,msg->main.post(()->fallback("Tracking stopped. Photo guide is ready.")));
            cameraLayer.removeAllViews();cameraLayer.addView(ar.view,fill());ar.resume();activeAr=true;styleAuto();
        }catch(Exception|LinkageError e){
            android.util.Log.w("PhotoRenderCapture","AR setup unavailable; using photo guide",e);installRequested=false;if(ar==null&&s!=null)try{s.close();}catch(Exception ignored){}
            fallback("AR isn't available here. Using photo guidance.");
        }
    }
    private void fallback(String reason){
        if(terminal||isFinishing())return;
        if(ar!=null){if(activeAr)try{ar.pause();}catch(Exception ignored){}activeAr=false;try{ar.close();}catch(Exception ignored){}ar=null;}
        flow.stop();dialogAuto=null;freshPhotoPreference=true;startPhotos();warning(reason+(store.tracked>0?" Tracked views remain separate; choose a source later.":""));
    }
    private void startPhotos(){
        if(photos!=null||terminal||!resumed||prompt)return;
        if(!photoNotice&&!getPreferences(MODE_PRIVATE).getBoolean("photoNotice",false)){
            prompt=true;
            new AlertDialog.Builder(this).setTitle("Photo guide")
                .setMessage(PHOTO_LIMIT+" Tracked capture is recommended when available. Photos stay local.")
                .setPositiveButton("Continue",(d,v)->{prompt=false;photoNotice=true;getPreferences(MODE_PRIVATE).edit().putBoolean("photoNotice",true).apply();startPhotos();})
                .setNegativeButton("Leave capture",(d,v)->{prompt=false;finish();})
                .setOnCancelListener(d->{prompt=false;finish();}).show();return;
        }
        cameraLayer.removeAllViews();int sourceEpoch=flow.beginSource();styleAuto();
        try{
            photos=new CapturePhotos(this,this,flow,sourceEpoch,msg->main.post(()->{
                if(terminal)return;flow.idle("CAMERA OFFLINE","Camera unavailable",msg,false);
            }));cameraLayer.addView(photos.view,fill());
            if(store.count>0&&referencePanel.getVisibility()!=View.VISIBLE){referencePanel.setVisibility(View.VISIBLE);styleAuto();loadReference();}
            final CapturePhotos starting=photos;final long started=SystemClock.elapsedRealtime();
            main.postDelayed(()->{if(!terminal&&resumed&&photos==starting&&lastReady<started){
                flow.idle("CAMERA OFFLINE","No camera frames yet","Close any other camera app, then tap Retry camera.",false);
            }},12_000);
            flow.idle("PHOTO GUIDE","Opening photo guide","No positional tracking. Use small steps and overlapping views.",false);
        }catch(Exception e){flow.idle("CAMERA OFFLINE","Camera unavailable",CaptureFlow.explain(e),false);}
    }
    private void denied(){if(prompt||terminal||!resumed)return;prompt=true;
        new AlertDialog.Builder(this).setTitle("Camera access is off").setMessage("Allow camera access to capture local views. You can still import existing photos from the project.")
            .setPositiveButton("Open settings",(d,v)->{prompt=false;startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())));})
            .setNegativeButton("Leave capture",(d,v)->{prompt=false;finish();}).setOnCancelListener(d->{prompt=false;finish();}).show();
    }
    @Override public void onRequestPermissionsResult(int r,String[] p,int[] result){super.onRequestPermissionsResult(r,p,result);if(r==PERM){
        if(result.length>0&&result[0]==PackageManager.PERMISSION_GRANTED)main.post(this::begin);else main.post(this::denied);
    }}
    @Override public void live(CaptureFlow.State s){
        main.post(()->{if(terminal||isFinishing()||!resumed)return;liveTime=SystemClock.elapsedRealtime();
            status.setText(s.status);status.setTextColor(s.tracked?LIME:PAPER);
            announce(announcer.tracking(s.status,s.title+". "+s.detail,liveTime));
            if(!s.metric.isEmpty())lastReady=liveTime;
            cameraFault="CAMERA OFFLINE".equals(s.status)&&ar==null;
            shutter.setText(cameraFault?"Retry camera":"Capture");shutter.setContentDescription(cameraFault?"Retry the rear camera":"Capture a new viewpoint");
            metric.setText(s.metric.isEmpty()?"VIEWPOINT GUIDE":s.metric.toUpperCase(Locale.US));
            if(liveTime>=transientUntil){headline.setText(s.title);hint.setText(s.detail);}
            reticle.update(s,shownCount);gauge.update(s,shownCount);
        });
    }
    @Override public void warning(String message){
        main.post(()->{if(terminal||isFinishing()||!resumed)return;
            long now=SystemClock.elapsedRealtime();transientUntil=now+2100;hint.setText(message);styleAuto();announce(announcer.warning(message,now));
        });
    }
    @Override public void saved(int total,boolean depth){
        main.post(()->{if(terminal||isFinishing())return;
            shownCount=total;counter.setText(countLabel());updateFinish();if(referencePanel.getVisibility()==View.VISIBLE)loadReference();
            if(resumed){counter.setTextColor(LIME);main.postDelayed(()->counter.setTextColor(PAPER),450);
                headline.setText(depth?"Depth view saved":"View saved");hint.setText(object?"Keep the object still and step sideways.":"Move along the wall, keeping features in common.");
                transientUntil=SystemClock.elapsedRealtime()+700;counter.announceForAccessibility("View "+total+" saved");}
        });
    }
    private void help(){
        if(flow==null||prompt||terminal||!resumed)return;pauseDialog();
        boolean tracked=ar!=null;
        String m=object?"1. Start about 0.5 m or more from a still, matte subject. Use a textured background.\n2. Walk around it at about the same distance. Keep two thirds of the previous view in frame.\n3. Add a higher pass for the top. Move your feet; turning in place or spinning the object breaks the geometry.":"1. Start in one corner with both wall and floor visible.\n2. Walk the perimeter in small steps; overlap the last frame. Do not just pan in place.\n3. Revisit corners from another height. Avoid mirrors and moving people.";
        m+="\n\n"+(tracked?"The orbit sectors or floor trail reflect actual camera positions, not surface completeness.":"Photo guide saves RGB only. Its overlap hint checks shared image detail; it does not measure pose, depth or coverage. Reconstruction is experimental and may lack reliable scale.");
        if(tracked)m+="\n\nDistance is an AR estimate. Room cells are 35 cm on the floor plane; the path measures horizontal travel between saved views.";
        if(tracked)m+="\n\nTracked mode uses Google Play Services for AR (ARCore), provided by Google and governed by the Google Privacy Policy.";
        AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle(object?"Object capture guide":"Room capture guide").setMessage(m)
            .setPositiveButton("Back to camera",(d,v)->returnToCamera())
            .setOnCancelListener(d->returnToCamera());
        if(!tracked)b.setNegativeButton("Check AR support",(d,v)->{
            prompt=false;
            if(store.count>store.tracked){prompt=true;
                new AlertDialog.Builder(this).setTitle("Try new tracked pass?")
                    .setMessage("Photos already saved have no measured camera positions. New tracked views form a separate pass; mixed views will not automatically fuse. Choose your source before reconstruction.")
                    .setPositiveButton("Check tracking",(dlg,which)->{discardDialog();checkTracking();})
                    .setNegativeButton("Stay",(dlg,which)->returnToCamera()).setOnCancelListener(dlg->returnToCamera()).show();
            }else {discardDialog();checkTracking();}
        });
        else b.setNegativeButton("Use photo guide",(d,v)->{prompt=false;photoChoice(()->{photoNotice=true;getPreferences(MODE_PRIVATE).edit().putBoolean("photoNotice",true).apply();fallback("Switched to photo guide. New photos have no tracking data.");});});
        b.show();
    }
    private void checkTracking(){
        if(photos!=null){photos.close();photos=null;}
        freshPhotoPreference=false;cameraLayer.removeAllViews();begin();
    }
    private void finishCapture(){
        if(flow==null||store==null||prompt||terminal||!resumed)return;
        pauseDialog();
        if(flow.busy()){returnToCamera();warning("Wait for this view to finish saving.");return;}
        if(!canFinish()){returnToCamera();warning(store.admission().next());return;}
        int eligible=store.admission().eligible;if(eligible<(object?18:22)){
            new AlertDialog.Builder(this).setTitle("Finish with "+eligible+(eligible==shownCount?" views?":" eligible views?"))
                .setMessage("More overlapping views usually recover more detail. You can keep capturing or return to review the available source options.")
                .setPositiveButton("Finish pass",(d,v)->accept()).setNegativeButton("Keep capturing",(d,v)->returnToCamera())
                .setOnCancelListener(d->returnToCamera()).show();return;}
        accept();
    }
    private void accept(){if(flow==null||store==null)return;if(flow.busy()){returnToCamera();warning("Wait for this view to finish saving.");return;}discardDialog();setResult(RESULT_OK,new Intent().putExtra("scan_dir",store.scan.getAbsolutePath()));finish();}
    private void leave(){
        if(startup.loading()||flow==null){
            startup.close();if(snapshotWorker!=null)snapshotWorker.interrupt();finish();return;
        }
        if(prompt||terminal||!resumed)return;pauseDialog();
        if(flow.busy()){returnToCamera();warning("Wait for this view to finish saving.");return;}
        if(shownCount==0){discardDialog();finish();return;}
        new AlertDialog.Builder(this).setTitle("Leave capture?").setMessage("Your "+shownCount+(shownCount==1?" saved view stays":" saved views stay")+" in this project.")
            .setPositiveButton("Save and leave",(d,v)->{discardDialog();finish();}).setNegativeButton("Stay",(d,v)->returnToCamera())
            .setOnCancelListener(d->returnToCamera()).show();
    }
}
