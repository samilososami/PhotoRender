package com.samilososami.photorender;
public class CaptureAdmissionTest {
    static int n;
    static void expect(boolean b,String m){if(!b)throw new AssertionError(m);n++;}
    static CaptureAdmission admission(FrameSources f){return new CaptureAdmission(f);}
    public static void main(String[] args){
        FrameSources rgb=new FrameSources();
        rgb.tracked("pass-a");expect(!admission(rgb).possible,"one calibrated tracked view insufficient");
        String next=admission(rgb).next();expect(next.contains("same tracked pass"),"same-pass guidance");
        FrameSources additional=new FrameSources();additional.tracked("pass-a");
        expect(CaptureAdmission.append(rgb,additional).possible&&rgb.allowed("tracked:pass-a"),"newly appended calibrated RGB view combines with saved view from same pass");
        FrameSources split=new FrameSources();
        split.tracked("depth-pass-a");FrameSources newPass=new FrameSources();newPass.tracked("depth-pass-b");
        CaptureAdmission.append(split,newPass);
        expect(!admission(split).possible&&!split.allowed("tracked:depth-pass-a"),"distinct depth origins do not qualify a tracked pass");
        expect(admission(split).next().contains("cannot be combined"),"truthful split-pass guidance");
        split.photo();expect(admission(split).possible&&split.allowed("photos")&&!split.allowed("auto"),"mixed three views qualify only as explicitly chosen photo source");
        FrameSources photo=new FrameSources();photo.photo();photo.photo();
        expect(!admission(photo).possible&&admission(photo).next().contains("Add 1 overlapping photo"),"two ordinary photos insufficient");
        photo.photo();expect(admission(photo).possible&&photo.allowed("photos"),"three ordinary photos eligible");
        FrameSources mixed=new FrameSources();mixed.tracked("a");mixed.photo();
        expect(!admission(mixed).possible,"one tracked one untracked insufficient");
        mixed.tracked("a");expect(admission(mixed).possible&&mixed.allowed("tracked:a")&&mixed.allowed("photos"),"mixed count offers coherent two-view tracked source or all three photos");
        FrameSources legacy=new FrameSources();legacy.tracked(null);legacy.tracked(" ");
        expect(!admission(legacy).possible&&!legacy.allowed("tracked:legacy")&&legacy.unknownOrigin==2,"unknown origin cannot qualify a tracking pass");
        legacy.tracked("legacy");expect(admission(legacy).possible&&legacy.allowed("photos")&&legacy.passes.isEmpty(),"three unknown-origin RGB views qualify for photo-only reconstruction");
        FrameSources invalid=new FrameSources();invalid.photo();invalid.unreadable=5;
        expect(!admission(invalid).possible&&admission(invalid).eligible==1,"unreadable/excluded views cannot inflate admission");
        System.out.println("PASS: "+n+" pass-aware capture admission assertions");
    }
}
