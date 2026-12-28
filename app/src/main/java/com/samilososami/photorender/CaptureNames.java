package com.samilososami.photorender;

import java.util.regex.Pattern;

/** Committed frame IDs and orphan outputs both reserve an append index. */
final class CaptureNames {
    private static final Pattern NAME=Pattern.compile("[0-9]+\\.(jpg|json|depth|conf)");
    static long index(String name){
        if(!NAME.matcher(name).matches())return -1;
        return Long.parseLong(name.substring(0,name.indexOf('.')));
    }
    static boolean sidecar(String name){return index(name)>=0&&name.endsWith(".json");}
    static String next(long max){
        if(max==Long.MAX_VALUE)throw new IllegalStateException("Frame index cannot be increased.");
        return String.format(java.util.Locale.US,"%05d",max+1);
    }
    private CaptureNames(){}
}
