package com.samilososami.photorender;

/** Capture and project use the same eligibility rules; depth alone never qualifies a pass. */
final class CaptureAdmission {
    final boolean possible;
    final int eligible, strongestPass, passes;
    CaptureAdmission(FrameSources inventory) {
        possible=inventory.possible();
        eligible=inventory.total;
        passes=inventory.passes.size();
        int max=0;
        for(int count:inventory.passes.values())max=Math.max(max,count);
        strongestPass=max;
    }
    static CaptureAdmission append(FrameSources existing,FrameSources added) {
        existing.total+=added.total;
        existing.untracked+=added.untracked;
        existing.unreadable+=added.unreadable;
        existing.unknownOrigin+=added.unknownOrigin;
        for(java.util.Map.Entry<String,Integer> pass:added.passes.entrySet())
            existing.passes.merge(pass.getKey(),pass.getValue(),Integer::sum);
        return new CaptureAdmission(existing);
    }
    String next(){
        if(possible)return "";
        String count=eligible+" eligible "+(eligible==1?"view":"views")+". ";
        if(passes>1)return count+"Tracking passes cannot be combined. Add a view in the same pass or use three overlapping photos.";
        if(strongestPass==1)return count+"Capture another view in the same tracked pass, or use three overlapping photos.";
        int remaining=Math.max(1,3-eligible);
        return count+"Add "+remaining+" overlapping "+(remaining==1?"photo":"photos")+
            " or capture two calibrated views in one tracking pass.";
    }
}
