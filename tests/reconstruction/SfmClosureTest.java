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
    try{ReconSfm.verifyRegistered(f,order(f.size(),seed),()->{});throw new AssertionError("cascade accepted");}
    catch(IOException e){check(e.getMessage().contains("Only 0 of 6"),"cascade removes secondary failures");}
    for(var x:f)check(x.v.r==null && x.v.c==null && x.v.featureDepth==null,"no feature leakage");
  }
  static void valid(int seed)throws Exception{
    // A, B and C share 12 good points. D contributes six more to A/B; D fails,
    // so group 2 may never become featureDepth even in A/B.
    var f=scene(new int[][]{{0,1,2},{0,1,2},{0,1},{2}});
    check(ReconSfm.verifyRegistered(f,order(f.size(),seed),()->{})==3,"stable valid core");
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
      check(ReconSfm.verifyRegistered(f,Arrays.asList(0,1,2),()->{})==3,
          "valid duplicate wins regardless of feature order");
      for (var c:f) {
        int n=0;
        for(float z:c.v.featureDepth)if(z>0)n++;
        check(n==12,"distinct landmarks retained once");
      }
    }
  }
  public static void main(String[] args)throws Exception{
    for(int i=0;i<8;i++){cascade(i);valid(i);}
    duplicateObservationOrder();
    var f=scene(new int[][]{{0,1},{0,2},{1,2},{0},{1},{2}});
    int[] ticks={0};try{ReconSfm.verifyRegistered(f,order(6,0),()->{if(++ticks[0]==13)throw new InterruptedIOException("cancel");});throw new AssertionError("cancel swallowed");}
    catch(InterruptedIOException e){check(ticks[0]==13,"second pass cancellation");}
    for(var x:f)check(x.v.featureDepth==null,"cancel before feature publication");
    System.out.println("PASS: "+checks+" SfM surviving-track closure assertions (8 camera orderings; fixed point, third-witness removal, stable valid core, duplicate observation order, cancellation).");
  }
}
