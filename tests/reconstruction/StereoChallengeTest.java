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
  // Same independently textured plane and camera path in every mode. A 4% stripe
  // follows the same world location at the claimed depth, including the false 2m prior.
  static List<View> narrow(float depth, boolean texture, boolean raw) {
    List<View> vs=plane(depth,texture,false,false);
    for(int k=0;k<vs.size();k++){
      View a=vs.get(k);
      if(raw) a.depthSource="arcore-raw";
      int off=(k-1)*(depth==1f?12:6);
      if(depth>0)for(int y=0;y<a.h;y++)for(int x=0;x<a.w;x++)
        if(x+off<47||x+off>=51) a.support[x+y*a.w]=0;
    }
    return vs;
  }
  static void narrowOrdinaryStereo() throws Exception {
    List<View> control=narrow(0,true,false);
    for(float predicted:new float[]{0f,1f,2f}){
      List<View> v=narrow(predicted,true,false);
      for(int i=0;i<v.size();i++){
        View a=v.get(i), c=control.get(i);
        List<View> near=neighbors(a,v,7,true), reference=neighbors(c,control,7,true);
        require(near.stream().map(b->b.id).toList().equals(reference.stream().map(b->b.id).toList()),
          "estimated stripe cannot choose the matcher neighbours");
        require(Arrays.equals(ReconStereo.range(a,near),ReconStereo.range(c,reference)),
          "estimated stripe cannot narrow or move the matcher range");
      }
      check("sub-threshold world stripe "+predicted,v,predicted==2f,predicted!=0f);
      // The independent gate vetoes gross contradictions rather than publishing a
      // fragment at a false depth, but ordinary stereo itself also must recover truth
      // if called without that veto. Matching sparse input retains valid depth pixels.
      for(View a:v) if(a.valid(SENSOR)<a.n*.055) ReconStereo.estimate(a,v,false,()->{});
      int[] stats=ReconScene.verify(v,()->{});
      require(stats[STEREO]==18144,"same independent stereo support, stripe="+predicted);
      // Only a non-vetoed path may publish a mesh.
      if(predicted!=2f){
        ReconVolume vol=new ReconVolume(v,false,false);
        for(View a:v) vol.integrate(a,()->{});
        ReconVolume.Mesh mesh=vol.surface(()->{});
        require(mesh.nv>20000&&mesh.nf>40000,"positive full surface");
        for(int i=0;i<mesh.nv;i++){
          if(Math.abs(Math.abs(mesh.xyz[i*3+2])-1)>.05)
            throw new AssertionError("positive mesh depth at vertex "+i);
        }
        require(predicted==0f?stats[SMOOTHED]==0:stats[SMOOTHED]>0,"valid sparse retained");
        System.out.printf(Locale.ROOT,"sub-threshold positive %.0f: stereo=%d estimated=%d mesh=%d/%d all vertices within 0.05 of Z=1%n",
          predicted,stats[STEREO],stats[SMOOTHED],mesh.nv,mesh.nf);
      }
    }
    check("sub-threshold raw biased",narrow(2,true,true),true,true);
    List<View> tiny=narrow(0,true,false);
    for(View a:tiny){for(int i=0;i<60;i++){a.z[i]=2;a.support[i]=SMOOTHED;}}
    check("under absolute minimum",tiny,false,false);
    for(View a:tiny)require(Arrays.equals(ReconStereo.range(a,neighbors(a,tiny,7,true)),new double[]{.18,7.5}),
       "even tiny estimated input cannot constrain the matcher");
  }
  public static void main(String[] args)throws Exception{
    check("biased",plane(2,true,false,false),true,true);
    check("matching",plane(1,true,false,false),false,true);
    check("textureless",plane(2,false,false,false),false,true);
    check("isolated sparse",plane(2,true,true,false),false,true);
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
    List<View> reference=plane(1,true,false,false);
    for(View a:reference)Arrays.fill(a.support,(byte)depthSupport("synthetic-reference"));
    check("controlled reference untouched",reference,false,false);
    for(int mode=0;mode<3;mode++){
      List<View> raw=plane(mode==0?1:2,mode!=2,false,false);
      for(View a:raw) {
        a.depthSource="arcore-raw";
        Arrays.fill(a.support,(byte)depthSupport(a.depthSource));
        require(a.support[0]==SMOOTHED && !independent(a.support[0]),"raw is not independent");
      }
      check(new String[]{"raw matching","raw biased","raw blank"}[mode],raw,mode==1,true);
      if(mode!=1){
        int[] stats=ReconScene.verify(raw,()->{});
        DepthCounts dc=depthCounts(raw);
        require(stats[SENSOR]==0 && dc.measured()==0 && dc.raw>0
                && dc.estimated()==dc.raw && dc.smoothed==0,
                "accepted raw retains nonzero estimate-only provenance");
      }
    }
    List<View> photo=plane(1,true,false,false);for(View a:photo)a.metric=false;
    check("photo untouched",photo,false,false);
    narrowOrdinaryStereo();
    System.out.println("PASS "+checks+" independent estimated depth assertions");
  }
}
