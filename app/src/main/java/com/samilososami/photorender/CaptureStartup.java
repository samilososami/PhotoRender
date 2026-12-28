package com.samilososami.photorender;

/** Main-thread lifecycle gate for the asynchronous draft snapshot. */
final class CaptureStartup {
    private boolean ready,closed;
    boolean install(){
        if(ready||closed)return false;
        ready=true;return true;
    }
    boolean mayBegin(boolean resumed){return ready&&!closed&&resumed;}
    boolean loading(){return !ready&&!closed;}
    void close(){closed=true;}
}
