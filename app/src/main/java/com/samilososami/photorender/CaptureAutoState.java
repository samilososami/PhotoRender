package com.samilososami.photorender;

/** A transient capture-dialog pause is not the same as stopping or changing tracking origins. */
final class CaptureAutoState {
    static final class Pause {
        final Object origin;
        final boolean wasEnabled;
        private Pause(Object origin, boolean enabled){this.origin=origin;this.wasEnabled=enabled;}
    }
    private boolean enabled;
    private Pause pending;
    synchronized boolean enabled(){return enabled;}
    synchronized boolean paused(){return pending!=null;}
    synchronized boolean toggle(){if(pending==null)enabled=!enabled;return enabled;}
    synchronized Pause pause(Object origin){
        if(pending==null)pending=new Pause(origin,enabled);
        enabled=false;
        return pending;
    }
    synchronized void resume(Pause request,Object origin,boolean allowed){
        if(request==null||request!=pending)return;
        enabled=allowed&&origin!=null&&origin==request.origin&&request.wasEnabled;
        pending=null;
    }
    synchronized void stop(){enabled=false;pending=null;}
}
