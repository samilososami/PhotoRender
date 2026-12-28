package com.samilososami.photorender;

/** Pure decision policy. Non-severe softness remains secondary to the actual next movement. */
final class CaptureGuidance {
    static final class Cue {
        final String title,detail;
        Cue(String t,String d){title=t;detail=d;}
    }
    static boolean severe(double edge,double previousEdge){
        return edge<.9 || (edge<2.8 && Double.isFinite(previousEdge) && previousEdge>=4 && edge<previousEdge*.45);
    }
    static Cue choose(boolean object,boolean ar,boolean first,boolean duplicate,boolean newLocation,
        boolean targetOff,float range,int sectors,int shared,boolean automatic,boolean unusable,boolean soft,boolean severe){
        return choose(object,ar,first,duplicate,newLocation,targetOff,range,sectors,shared,automatic,unusable,soft,severe,false);
    }
    static Cue choose(boolean object,boolean ar,boolean first,boolean duplicate,boolean newLocation,
        boolean targetOff,float range,int sectors,int shared,boolean automatic,boolean unusable,boolean soft,boolean severe,boolean resuming){

        if(unusable)return new Cue("The camera needs more detail","Uncover the lens or aim at a well-lit, textured surface.");
        if(severe)return new Cue("Hold still and check focus","Very little sharp detail. Hold steady or add light before capturing.");
        String title,detail;
        if(first&&!ar&&resuming){
            if(duplicate){title="Move to a new viewpoint";detail="This matches the last saved view closely. Step sideways before capturing.";}
            else if(shared>=3){title="Shared detail found";detail="Keep the last view in frame, then take the next view.";}
            else{title="Continue your capture";detail=object?"Compare Last view. Move around the object with two-thirds overlap.":"Compare Last view. Move along the wall and keep a corner visible.";}
        }else if(first){
            title=object?"Center your subject":"Start at a room corner";
            detail=object?"Frame the whole object. Take the first view from the side.":"Face a textured wall. Keep the floor and a corner in view.";
        }else if(targetOff){
            title="Bring the aim point back";detail="Keep the same object framed as you move around it.";
        }else if(ar&&object&&range<.42f){
            title="Step back a little";detail="Aim from about 0.5 m or more for better depth.";
        }else if(ar){
            if(duplicate||!newLocation){
                title=object?"Step sideways":"Move along the wall";
                detail=object?"Walk around the object rather than turning it.":"Step to a new position; include part of the last wall.";
            }else if(object&&sectors>=13){
                title="Add a higher pass";detail="Tilt down slightly to capture the top and any missing sides.";
            }else{
                title=automatic?"Next viewpoint ready":"Take the next view";detail="Keep about two thirds of the previous view in frame.";
            }
        }else if(duplicate){
            title="Move to a new viewpoint";detail="Standing still adds another copy, not another angle.";
        }else if(shared>=3){
            title="Shared detail found";detail="Hold steady, then take the next view.";
        }else{
            title="Keep the last view in sight";detail=object?"Take a small step around it. Aim for two-thirds overlap.":"Move along the wall and keep a corner from the last view visible.";
        }
        // Luminance edge score is only a heuristic; lack of texture is not proof of motion blur.
        if(soft&&!detail.startsWith("Hold steady"))detail+=" Check focus.";
        return new Cue(title,detail);
    }
    /** Spoken alerts only for transitions to failed/recovered tracking and explicit requests, not per-frame poses. */
    static final class Announcer {
        private String lastMessage="", pendingStatus="", spokenStatus="";
        private long changedAt=0,lastAt=Long.MIN_VALUE/2;
        String tracking(String status,String detail,long now){
            if(!status.equals(pendingStatus)){pendingStatus=status;changedAt=now;}
            if(status.equals(spokenStatus)||now-changedAt<800)return null;
            boolean recovered=status.startsWith("TRACKING")&&(spokenStatus.equals("SEARCHING")||spokenStatus.equals("RELOCALIZING")||spokenStatus.equals("SYNCING"));
            boolean failed=status.equals("SEARCHING")||status.equals("RELOCALIZING")||status.equals("CAMERA OFFLINE");
            if(!recovered&&!failed){spokenStatus=status;return null;}
            if(now-lastAt<1800)return null;
            spokenStatus=status;return warning(recovered?"Tracking restored.":detail,now);
        }
        String warning(String message,long now){
            if(message==null||message.isEmpty())return null;
            if(message.equals(lastMessage)&&now-lastAt<5000)return null;
            if(now-lastAt<1200)return null;
            lastMessage=message;lastAt=now;return message;
        }
    }
    private CaptureGuidance(){}
}
