package com.samilososami.photorender;
import java.nio.*;
import java.util.Random;
/** Run tests/capture/verify.sh with any desktop JDK, no device required. */
public class CaptureSignalTest {
    static int n;
    static void verify(boolean ok,String msg){if(!ok)throw new AssertionError(msg);n++;}
    static void eq(float actual,float expect,String msg){verify(Math.abs(actual-expect)<.0001,msg+": "+actual+" != "+expect);}
    static float[] pose(double radians,float radius){return new float[]{1,0,0,0,0,1,0,0,0,0,1,0,(float)(radius*Math.sin(radians)),0,(float)(radius*Math.cos(radians)),1};}
    static CaptureSignal signal(byte[] data,int w,int h){return new CaptureSignal(ByteBuffer.wrap(data),w,1,w,h);}
    static int u16(byte[] z,int idx){return (z[2*idx]&255)|((z[idx*2+1]&255)<<8);}
    public static void main(String[] args){
        ByteBuffer l=ByteBuffer.allocate(32),u=ByteBuffer.allocate(13),v=ByteBuffer.allocate(13);
        l.position(3);u.position(2);v.position(3);
        for(int yy=0;yy<4;yy++)for(int xx=0;xx<4;xx++)l.put(3+yy*6+xx,(byte)(yy*4+xx));
        for(int yy=0;yy<2;yy++)for(int xx=0;xx<2;xx++){u.put(2+yy*5+xx*2,(byte)(105+yy*2+xx));v.put(3+yy*5+xx*2,(byte)(45+yy*2+xx));}
        byte[] nv=CaptureSignal.packNv21(new ByteBuffer[]{l,u,v},new int[]{6,5,5},new int[]{1,2,2},4,4);
        for(int i=0;i<16;i++)verify(nv[i]==i,"luma plane, no padding");
        for(int i=0;i<4;i++){verify(nv[16+2*i]==45+i,"V interleaved first");verify(nv[17+2*i]==105+i,"U interleaved second");}
        int W=4,H=3,row=26,stride=4,base=3;ByteBuffer z=ByteBuffer.allocate(90).order(ByteOrder.nativeOrder());
        z.position(base);for(int y=0;y<H;y++)for(int x=0;x<W;x++)z.putShort(base+y*row+x*stride,(short)(8000+y*1000+x*121));
        float[] uv={.125f,.1666f, .875f,.1666f, .125f,.8333f,.875f,.8333f, -0.02f,.3f, .5f,1, Float.NaN,.5f};
        byte[] out=CaptureSignal.align(z,row,stride,W,H,uv);
        verify(u16(out,0)==8000&&u16(out,1)==8363,"padded source row and pixel stride");
        verify(u16(out,2)==10000&&u16(out,3)==10363,"unsigned little-endian millimeters");
        verify(u16(out,4)==0&&u16(out,5)==0&&u16(out,6)==0,"crop invalidation");
        ByteBuffer confidence=ByteBuffer.allocate(72);confidence.position(2);
        for(int y=0;y<H;y++)for(int x=0;x<W;x++)confidence.put(2+y*20+x*3,(byte)(101+y*8+x));
        byte[] ac=CaptureSignal.alignConfidence(confidence,20,3,W,H,uv);
        verify((ac[0]&255)==101&&(ac[3]&255)==120&&ac[4]==0&&ac[6]==0,"confidence follows exact depth crop and strides");
        int tw=80,th=60;byte[] dz=new byte[tw*th*2],qc=new byte[tw*th];for(int i=0;i<qc.length;i++){dz[i*2+1]=6;qc[i]=(byte)205;}
        verify(CaptureSignal.usableRaw(dz,qc,tw,th,true),"well-distributed confident raw depth accepted");
        java.util.Arrays.fill(qc,(byte)80);verify(!CaptureSignal.usableRaw(dz,qc,tw,th,false),"low-confidence depth falls back to dense");
        for(int i=0;i<tw*15;i++)qc[i]=(byte)240;
        verify(!CaptureSignal.usableRaw(dz,qc,tw,th,true),"confident top stripe alone insufficient for subject");
        float[] corners=new float[12];CaptureSignal.rgbGrid(corners,3,2,12,8);eq(corners[0],1.5f,"first X");eq(corners[11],5.5f,"last Y");
        float[] k={322,334,5.75f,3.8f},dk=CaptureSignal.scaleK(k,12,8,3,2);
        for(int i=0;i<6;i++){eq((i%3-dk[2])/dk[0],(corners[2*i]-k[2])/k[0],"same X ray");eq((i/3-dk[3])/dk[1],(corners[2*i+1]-k[3])/k[1],"same Y ray");}
        CaptureSignal.Path path=new CaptureSignal.Path();
        for(int i=0;i<16;i++){float[] p=pose((i+.4)*2*Math.PI/16,1);path.add(p,i<3?null:new float[3]);}
        var m=path.map(pose(0,1));verify(Integer.bitCount(m.mask)==16,"orbit includes previous positions after target lock");
        verify(m.cells>6 && m.path.length==32 && m.meters>5.5 && m.meters<6.0,"room trail reflects accepted positions");
        CaptureSignal.Path stationary=new CaptureSignal.Path();
        for(int i=0;i<10;i++)stationary.add(pose(1,1),new float[3]);
        verify(Integer.bitCount(stationary.map(null).mask)==1&&stationary.map(null).cells==1,"stationary camera is not coverage");
        int w=160,h=120;byte[] blank=new byte[w*h];CaptureSignal dark=signal(blank,w,h);verify(dark.unusable(),"lens cap");
        byte[] tex=new byte[w*h];Random rand=new Random(31);
        for(int y=0;y<h;y++)for(int x=0;x<w;x++)tex[y*w+x]=(byte)(32+rand.nextInt(181));
        CaptureSignal first=signal(tex,w,h);verify(!first.unusable()&&!first.soft(),"textured exposure");
        byte[] step=new byte[tex.length];for(int y=0;y<h;y++)for(int x=0;x<w;x++)step[y*w+x]=tex[y*w+Math.max(0,x-8)];
        CaptureSignal neighbor=signal(step,w,h);
        verify(first.difference(first)==0,"duplicate detection");verify(neighbor.difference(first)>10,"changed image signal");
        verify(neighbor.shared(first)>=15,"translated texture shares distinctive features");
        byte[] other=new byte[tex.length];rand.nextBytes(other);verify(signal(other,w,h).shared(first)<3,"unrelated views not labeled overlapping");
        verify(CaptureSignal.manualReference(null,1,false,true),"legacy native photo can seed");
        verify(CaptureSignal.manualReference("camera-photo",1,false,true),"explicit native photo can seed");
        verify(!CaptureSignal.manualReference("import",1,false,true),"imported camera modes do not seed");
        verify(!CaptureSignal.manualReference("camera-tracked",1,true,true),"AR views do not seed photo guide");
        verify(!CaptureSignal.manualReference(null,0,false,true),"missing timestamp is not verified native capture");
        verify(!CaptureSignal.manualReference("camera-photo",1,false,false),"excluded prior image does not seed");
        verify(CaptureSignal.compatibleReference(true,640,480,90,640,480,90),"same native dimensions and orientation");
        verify(!CaptureSignal.compatibleReference(true,640,480,90,480,640,90),"different native dimensions skip");
        verify(!CaptureSignal.compatibleReference(true,640,480,90,640,480,0),"different display/sensor orientation skip");
        verify(!CaptureSignal.compatibleReference(false,640,480,90,640,480,90),"different capture source skips");
        verify(CaptureSignal.sameCamera("0","0"),"same logical camera matches");
        verify(!CaptureSignal.sameCamera("0","2"),"changed logical camera skips reference");
        verify(!CaptureSignal.sameCamera("0",""),"unknown current camera skips known stored camera");
        verify(CaptureSignal.sameCamera("", "0"),"legacy camera identity unknown; other native compatibility still required");
        int[] jpeg=new int[CaptureSignal.SW*CaptureSignal.SH];
        for(int i=0;i<jpeg.length;i++){
            int y0=first.thumbnail[i]&255,expanded=(int)Math.round((y0-16)*255.0/219.0);
            jpeg[i]=0xff000000|(expanded<<16)|(expanded<<8)|expanded;
        }
        CaptureSignal resumed=CaptureSignal.rgbReference(jpeg);
        verify(Double.isNaN(resumed.edge),"decoded reference never masquerades as native blur score");
        verify(first.nearReference(resumed),"same view matches despite limited/full-range conversion");
        verify(!neighbor.nearReference(resumed),"translated camera view not rejected as duplicate");
        verify(!signal(other,w,h).nearReference(resumed),"unrelated view not rejected as duplicate");
        java.util.Arrays.fill(jpeg,0xff808080);
        verify(!first.nearReference(CaptureSignal.rgbReference(jpeg)),"untextured reference cannot prove duplicate");
        System.out.println("PASS: "+n+" signal, geometry and depth assertions");
    }
}
