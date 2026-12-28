package com.samilososami.photorender;
import java.util.*;
import java.io.*;
import static com.samilososami.photorender.ReconScene.*;
import org.opencv.core.Point;

public class SfmClosureTest {
  static int checks;
  static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);checks++;}
  static ArrayList<ReconSfm.F> scene(int[][] observed){
    double[][] landmarks=new double[30][3];
    for(int i=0;i<30;i++)landmarks[i]=new double[]{-.7+.65*(i%3),-.55+.3*((i/3)%4),2+.1*(i%5)};
    ArrayList<ReconSfm.F> frames=new ArrayList<>();
    for(int id=0;id<observed.length;id++){
      View v=new View("v"+id,200,160,new int[32000],new double[]{150,150,99.5,79.5});
      v.setRt(new double[]{1,0,0,0,1,0,0,0,1},new double[]{.02*id,0,0});
      int[] groups=observed[id];Point[] px=new Point[groups.length*6];double[][] mapped=new double[px.length][];
      for(int k=0;k<px.length;k++){
        double[] xyz=landmarks[groups[k/6]*6+k%6];double[] uvz=new double[3];v.project(xyz,uvz);
        px[k]=new Point((uvz[0]-v.k[2])/v.k[0],(uvz[1]-v.k[3])/v.k[1]); mapped[k]=xyz;
      }
      ReconSfm.F f=new ReconSfm.F(v,null,px,150);System.arraycopy(mapped,0,f.map,0,mapped.length);frames.add(f);
    }
    return frames;
  }
  static List<Integer> order(int n, int seed){
    ArrayList<Integer> regs=new ArrayList<>();for(int i=0;i<n;i++)regs.add(i);
    Collections.shuffle(regs,new Random(seed));return regs;
  }
  static void cascade(int seed)throws Exception{
    var f=scene(new int[][]{{0,1},{0,2},{1,2},{0},{1},{2}});
    // Every initially retained camera has 12 projected observations. A/B/D, A/C/E,
    // B/C/F have six common landmarks each; D/E/F fail per-camera-count gate.
    try{ReconSfm.verifyRegistered(f,order(f.size(),seed),.1,()->{});throw new AssertionError("cascade accepted");}
    catch(IOException e){check(e.getMessage().contains("Only 0 of 6"),"cascade removes secondary failures");}
    for(var x:f)check(x.v.r==null && x.v.c==null && x.v.featureDepth==null,"no feature leakage");
  }
  static void valid(int seed)throws Exception{
    // A, B and C share 12 good points. D contributes six more to A/B; D fails,
    // so group 2 may never become featureDepth even in A/B.
    var f=scene(new int[][]{{0,1,2},{0,1,2},{0,1},{2}});
    check(ReconSfm.verifyRegistered(f,order(f.size(),seed),.1,()->{})==3,"stable valid core");
    for(int i=0;i<3;i++){
      var v=f.get(i).v;check(v.r!=null&&v.featureDepth!=null,"retained features");
      int c=0;for(float z:v.featureDepth)if(z>0)c++;check(c==12,"no orphan feature depths; got "+c);
    }
    check(f.get(3).v.r==null&&f.get(3).v.featureDepth==null,"pruned no features");
  }
  static void duplicateObservationOrder() throws Exception {
    for (int badGroup : new int[]{0,2}) {
      var f=scene(new int[][]{{0,1,0},{0,1},{0,1}});
      for(int j=badGroup*6;j<badGroup*6+6;j++) f.get(0).xy[j].x += 2.72/150.;
      check(ReconSfm.verifyRegistered(f,Arrays.asList(0,1,2),.1,()->{})==3,
          "valid duplicate wins regardless of feature order");
      for (var c:f) {
        int n=0;
        for(float z:c.v.featureDepth)if(z>0)n++;
        check(n==12,"distinct landmarks retained once");
      }
    }
  }
  // Distinct records, including mild per-record camera roll and plausible centre
  // resection jitter. Image bearings below always come from the stated true centres.
  static ArrayList<ReconSfm.F> stops(double[] centre,double[] jitter,double scale,double z0) {
    double[][] landmarks=new double[30][];
    for(int i=0;i<30;i++)landmarks[i]=new double[]{scale*z0*(-.32+.25*(i%3)),
        scale*z0*(-.26+.14*((i/3)%4)),scale*z0*(.88+.08*(i%5))};
    var frames=new ArrayList<ReconSfm.F>();
    for(int id=0;id<centre.length;id++){
      View v=new View("stop-"+id,200,160,new int[32000],new double[]{150,150,99.5,79.5});
      double t=(id%5)*Math.toRadians(2),c=Math.cos(t),s=Math.sin(t);
      double[] r={c,-s,0,s,c,0,0,0,1};
      v.setRt(r,new double[]{-c*centre[id]*scale,-s*centre[id]*scale,0});
      Point[] xy=new Point[landmarks.length];
      for(int j=0;j<xy.length;j++){
        double[] uv=new double[3];v.project(landmarks[j],uv);
        xy[j]=new Point((uv[0]-v.k[2])/v.k[0],(uv[1]-v.k[3])/v.k[1]);
      }
      v.setRt(r,new double[]{-c*(centre[id]+jitter[id])*scale,-s*(centre[id]+jitter[id])*scale,0});
      var f=new ReconSfm.F(v,null,xy,150);
      System.arraycopy(landmarks,0,f.map,0,xy.length);frames.add(f);
    }
    return frames;
  }
  static void repeatedStops() throws Exception {
    for(double scale:new double[]{.3,1,8}) for(int orderSeed=0;orderSeed<4;orderSeed++) {
      for(int n:new int[]{3,12,20}) {
        int unique=n==3?2:3;
        double[] x=new double[n],jitter=new double[n];
        for(int i=0;i<n;i++) { x[i]=.15*(i%unique); jitter[i]=.0007*(i/unique); }
        var frames=stops(x,jitter,scale,1.2);
        try {
          int got=ReconSfm.verifyRegistered(frames,order(n,orderSeed),.15*scale,()->{});
          check(n==12 && got==3,"only three independent centres retained at 3-of-12 floor");
          for(int i=0;i<n;i++) check((frames.get(i).v.r!=null)==(i<3),
              "stable representative ids, unaffected by registration order");
        } catch(IOException e) {
          check(n==3?e.getMessage().contains("Only 0 of 3"):
              n==20 && e.getMessage().contains("Only 3 of 20"),"repeats cannot satisfy coverage: "+e);
        }
      }
      // Clear transverse parallax at close range. Tiny absolute centre spacing in an
      // arbitrary-scale project alone must not trigger deduplication.
      var close=stops(new double[]{0,.003,.006},new double[3],scale,.06);
      check(ReconSfm.verifyRegistered(close,order(3,orderSeed),.16*scale,()->{})==3,
          "nearby independent close-up perspectives survive");
      // A redundant third camera fit drifts outside the tight radius, yet a rotation
      // maps its actual image bearings to A's with zero residual.
      var roll=stops(new double[]{0,.15,0},new double[]{0,0,.006},scale,1);
      try {
        ReconSfm.verifyRegistered(roll,order(3,orderSeed),.15*scale,()->{});
        throw new AssertionError("roll and jitter counted as a third perspective");
      } catch(IOException e){check(e.getMessage().contains("Only 0 of 3"),"rotation-only image gate");}
    }
  }
  public static void main(String[] args)throws Exception{
    for(int i=0;i<8;i++){cascade(i);valid(i);}
    duplicateObservationOrder();
    repeatedStops();
    var f=scene(new int[][]{{0,1},{0,2},{1,2},{0},{1},{2}});
    int[] ticks={0};try{ReconSfm.verifyRegistered(f,order(6,0),.1,()->{
      ticks[0]++; if(f.get(3).v.r==null)throw new InterruptedIOException("cancel");
    });throw new AssertionError("cancel swallowed");}
    catch(InterruptedIOException e){check(ticks[0]>6 && f.get(0).v.r!=null,"cancel in second pass");}
    for(var x:f)check(x.v.featureDepth==null,"cancel before feature publication");
    System.out.println("PASS: "+checks+" SfM surviving-track closure assertions (8 camera orderings; fixed point, third-witness removal, stable valid core, distinct rays/centres, scale/roll/repeats, cancellation).");
  }
}
