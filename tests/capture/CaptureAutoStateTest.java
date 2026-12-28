package com.samilososami.photorender;

/** Deterministic state checks for all modal return/stop paths without a fictitious AR device. */
public final class CaptureAutoStateTest {
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    public static void main(String[] args){
        CaptureAutoState state=new CaptureAutoState(); Object origin=new Object(),other=new Object();
        check(state.toggle(),"auto enabled");
        for(String dialog:new String[]{"Guide→Back to camera","Back→Stay","Finish→Keep capturing","insufficient Finish","busy Finish","cancel dialog"}){
            CaptureAutoState.Pause token=state.pause(origin);
            check(!state.enabled()&&state.paused(),dialog+" blocks automatic capture");
            check(!state.toggle(),"toggle unavailable while modal pause pending");
            state.resume(token,origin,true);
            check(state.enabled()&&!state.paused(),dialog+" restores prior auto");
        }
        CaptureAutoState.Pause guide=state.pause(origin),confirm=state.pause(origin);
        check(guide==confirm,"nested photo-guide confirmation carries same pause token");
        state.resume(confirm,origin,true);check(state.enabled(),"nested Stay resumes");
        check(!state.toggle(),"manual mode");
        CaptureAutoState.Pause manual=state.pause(origin);state.resume(manual,origin,true);
        check(!state.enabled(),"manual mode must remain off");
        for(String reason:new String[]{"onPause","actual leave","camera failure","save failure","source-switch"}){
            check(state.toggle(),"reenable for "+reason);
            CaptureAutoState.Pause token=state.pause(origin);state.stop();state.resume(token,origin,true);
            check(!state.enabled()&&!state.paused(),reason+" invalidates pending restore");
        }
        state.toggle(); CaptureAutoState.Pause switched=state.pause(origin);state.resume(switched,other,true);
        check(!state.enabled(),"different AR origin cannot restore");
        for(String reason:new String[]{"not resumed","inactive AR","terminal","camera fault"}){
            state.toggle();CaptureAutoState.Pause token=state.pause(origin);state.resume(token,origin,false);
            check(!state.enabled(),reason+" denies restore");
        }
        state.toggle();CaptureAutoState.Pause stale=state.pause(origin);state.stop();state.toggle();
        CaptureAutoState.Pause current=state.pause(origin);state.resume(stale,origin,true);
        check(!state.enabled()&&state.paused(),"stale callback cannot release newer modal pause");
        state.resume(current,origin,true);check(state.enabled(),"current callback can restore");
        state.stop();CaptureAutoState.Pause photo=state.pause(null);state.resume(photo,null,true);
        check(!state.enabled(),"photo-only has no automatic tracked capture");
        System.out.println("PASS: capture modal auto restore, nested dialogs, manual mode, source identity, lifecycle/terminal/failure invalidation and stale callback isolation.");
    }
}
