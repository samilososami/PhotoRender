package com.samilososami.photorender;
import java.io.IOException;
import java.util.*;
import static com.samilososami.photorender.ReconScene.*;

/** Exact production gate against identical calibrated image disparities, differing only in source depth. */
public final class StereoChallengeTest {
  static int checks;
  static void require(boolean passed, String label) {
    if (!passed) throw new AssertionError(label);
    checks++;
  }
  static List<View> plane(float predicted, boolean texture, boolean partial, boolean mixed) {
    int w=100,h=80;
    int[] tex=new int[200*h];
    Random random=new Random(54321);
    for(int i=0;i<tex.length;i++){int g=texture?random.nextInt(256):128;tex[i]=(g<<16)|(g<<8)|g;}
    List<View> vs=new ArrayList<>();
    for(int shift: new int[]{-12,0,12}){
      int[] rgb=new int[w*h];
      for(int y=0;y<h;y++)for(int x=0;x<w;x++)rgb[x+y*w]=tex[40+x+shift+y*200];
      View a=new View("x"+shift,w,h,rgb,new double[]{100,100,49.5,39.5});
      a.ar(new double[]{1,0,0,0,0,1,0,0,0,0,1,0,shift*.01,0,0,1});
      if(predicted>0){
        boolean sensor=mixed&&shift==0;
        Arrays.fill(a.z,sensor?1f:predicted);
        Arrays.fill(a.support,(byte)(sensor?SENSOR:SMOOTHED));
        if(partial)for(int y=0;y<h;y++)for(int x=0;x<w;x++)
          if(x<47||x>=51) a.support[x+y*w]=0; // 4%, routes through ordinary stereo
      }
      vs.add(a);
    }
    return vs;
  }
  static void check(String label, List<View> vs, boolean expected, boolean shouldProbe) throws Exception {
    byte[][] support=new byte[vs.size()][];
    float[][] z=new float[vs.size()][];
    for(int i=0;i<vs.size();i++){support[i]=vs.get(i).support.clone();z[i]=vs.get(i).z.clone();}
    ReconStereoChallenge.Result actual=ReconStereoChallenge.evaluate(vs, 6, ()->{});
    System.out.printf(Locale.ROOT,"%s: tested=%d, verified=%d, conflict=%d, rejected=%b%n",
        label,actual.tested,actual.verified,actual.conflictingViews,actual.contradictory);
    require(actual.contradictory==expected,label+" expected rejection="+expected);
    require((actual.tested>0)==shouldProbe,label+" probe policy");
    for(int i=0;i<vs.size();i++)
      require(Arrays.equals(support[i],vs.get(i).support)&&Arrays.equals(z[i],vs.get(i).z),
          label+" input observations untouched");
    if (expected) {
      boolean failed=false;
      try{ReconStereoChallenge.check(vs,6,()->{});}
      catch(IOException e){failed=e.getMessage().contains("conflicts");}
      require(failed,label+" actual gate rejects before fusion");
    }
  }
  static List<View> stripe(float depth, boolean texture, boolean mixed) {
    List<View> vs=plane(depth,texture,false,mixed);
    for(int i=0;i<vs.size();i++){
      View a=vs.get(i);
      // The correct stripe follows the same world strip as the camera moves;
      // the historical biased case deliberately retains the image-center strip.
      int offset=depth==1f?(i-1)*12:0;
      for(int y=0;y<a.h;y++)for(int x=0;x<a.w;x++)
        if(a.support[x+y*a.w]==SMOOTHED && (x+offset<46||x+offset>=54)) a.support[x+y*a.w]=0;
    }
    return vs;
  }
  public static void main(String[] args)throws Exception{
    check("biased",plane(2,true,false,false),true,true);
    check("matching",plane(1,true,false,false),false,true);
    check("textureless",plane(2,false,false,false),false,true);
    check("sparse",plane(2,true,true,false),false,false);
    check("partial biased",stripe(2,true,false),true,true);
    check("partial matching",stripe(1,true,false),false,true);
    check("partial textureless",stripe(2,false,false),false,true);
    // The full independent-reference center view is good. Neither isolated
    // biased 8% strip has agreement with the other estimated camera.
    check("partial biased + independent",stripe(2,true,true),false,true);
    check("partial matching + independent",stripe(1,true,true),false,true);
    check("mixed matching",plane(1,true,false,true),false,true);
    check("mixed biased",plane(2,true,false,true),true,true);
    check("no prior",plane(0,true,false,false),false,false);
    List<View> raw=plane(1,true,false,false);
    for(View a:raw)Arrays.fill(a.support,(byte)SENSOR);
    check("raw untouched",raw,false,false);
    List<View> photo=plane(1,true,false,false);for(View a:photo)a.metric=false;
    check("photo untouched",photo,false,false);
    System.out.println("PASS "+checks+" independent dense-estimated depth assertions");
  }
}
