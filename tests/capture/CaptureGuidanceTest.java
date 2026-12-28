package com.samilososami.photorender;
public class CaptureGuidanceTest {
    static int n;
    static void expect(boolean b,String m){if(!b)throw new AssertionError(m);n++;}
    public static void main(String[] args){
        var first=CaptureGuidance.choose(true,false,true,false,true,false,Float.NaN,0,-1,false,false,true,false);
        expect(first.title.equals("Center your subject")&&first.detail.contains("Check focus"),"softness secondary on first image");
        var dup=CaptureGuidance.choose(true,false,false,true,false,false,Float.NaN,0,9,false,false,true,false);
        expect(dup.title.equals("Move to a new viewpoint"),"duplicate warning survives mild softness");
        var overlap=CaptureGuidance.choose(true,false,false,false,true,false,Float.NaN,0,7,false,false,true,false);
        expect(overlap.title.equals("Shared detail found"),"shared feature guidance survives mild softness");
        var orbit=CaptureGuidance.choose(true,true,false,false,false,false,.6f,3,0,true,false,true,false);
        expect(orbit.title.equals("Step sideways"),"orbit remains primary");
        var top=CaptureGuidance.choose(true,true,false,false,true,false,.8f,13,0,true,false,true,false);
        expect(top.title.equals("Add a higher pass"),"higher pass guidance survives softness");
        var severe=CaptureGuidance.choose(true,true,false,false,true,false,.8f,13,0,true,false,true,true);
        expect(severe.title.equals("Hold still and check focus"),"severe lack of sharpness gets priority");
        expect(CaptureGuidance.severe(.5,Double.NaN),"near-blank texture blocks auto");
        expect(CaptureGuidance.severe(2.2,8.0),"major sharpness drop blocks auto");
        expect(!CaptureGuidance.severe(4.0,Double.NaN),"mild softness permits auto without suppressing movement guidance");
        expect(!CaptureGuidance.severe(2.2,2.4),"stable naturally low detail is not falsely marked sudden blur");
        var a=new CaptureGuidance.Announcer();
        expect(a.tracking("TRACKING / RGB","ready",0)==null,"no repeated initial pose announcement");
        expect(a.tracking("SEARCHING","Lost tracking",200)==null,"wait for stable failure");
        expect(a.tracking("SEARCHING","Lost tracking",1000).equals("Lost tracking"),"stable tracking loss announces");
        expect(a.tracking("SEARCHING","Lost tracking",2000)==null,"no every-frame repeat");
        expect(a.tracking("TRACKING / RGB","ready",2200)==null,"restore delay");
        expect(a.tracking("TRACKING / RGB","ready",3200).equals("Tracking restored."),"recovery spoken");
        expect(a.warning("Move sideways",4400).equals("Move sideways"),"explicit rejected capture spoken");
        expect(a.warning("Move sideways",6000)==null,"identical warning de-duplicated");
        expect(a.warning("Move sideways",9900).equals("Move sideways"),"later meaningful retry speaks");
        System.out.println("PASS: "+n+" guidance and accessibility assertions");
    }
}
