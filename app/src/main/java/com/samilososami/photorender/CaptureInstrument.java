package com.samilososami.photorender;
import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Ground path and object bearing sectors are driven only by accepted tracked camera positions. */
final class CaptureInstrument extends View{
    static final int PAPER=0xfff2efe9,LIME=0xffc9f96b,FAINT=0xff53615b,COAL=0xff111615;
    final Paint p=new Paint(1);final int type;CaptureFlow.State state;int count;
    final float density;final boolean object;
    CaptureInstrument(Context ctx,int type,boolean obj){super(ctx);this.type=type;object=obj;density=ctx.getResources().getDisplayMetrics().density;setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
    void update(CaptureFlow.State s,int n){state=s;count=n;invalidate();}
    float d(float dp){return dp*density;}
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);float w=getWidth(),h=getHeight(),cx=w/2,cy=h/2;
        if(type==0){
            float len=d(20),r=Math.min(w*.31f,h*.255f);
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(d(1.6f));p.setStrokeCap(Paint.Cap.SQUARE);
            for(int i=0;i<2;i++)for(int j=0;j<2;j++){
                float sx=i==0?-1:1,sy=j==0?-1:1,x=cx+sx*r,y=cy+sy*r;
                p.setColor(0x990c100e);p.setStrokeWidth(d(3.2f));
                c.drawLine(x,y,x-sx*len,y,p);c.drawLine(x,y,x,y-sy*len,p);
                p.setColor(0xddffffff);p.setStrokeWidth(d(1.35f));c.drawLine(x,y,x-sx*len,y,p);c.drawLine(x,y,x,y-sy*len,p);
            }
            p.setColor(0x990b0f0d);p.setStrokeWidth(d(3));c.drawLine(cx-d(5),cy,cx+d(5),cy,p);c.drawLine(cx,cy-d(5),cx,cy+d(5),p);
            p.setColor(0xddf4f4e9);p.setStrokeWidth(d(1));c.drawLine(cx-d(5),cy,cx+d(5),cy,p);c.drawLine(cx,cy-d(5),cx,cy+d(5),p);
            if(state!=null && state.tracked && Float.isFinite(state.ax)&&state.ax>=0&&state.ax<=1&&state.ay>=0&&state.ay<=1){
                p.setStrokeWidth(d(1.2f));p.setColor(LIME);float x=state.ax*w,y=state.ay*h;
                c.drawCircle(x,y,d(10),p);p.setStyle(Paint.Style.FILL);c.drawCircle(x,y,d(2),p);
            }
            return;
        }
        CaptureSignal.MapData m=state==null?null:state.map;
        if(state==null||!state.ar||object){
            float r=Math.min(w,h)*.40f;RectF circle=new RectF(cx-r,cy-r,cx+r,cy+r);
            boolean map=m!=null&&m.hasTarget&&state.ar;
            for(int i=0;i<16;i++){
                p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(d((map&&m.sector==i)?3.3f:2.1f));
                p.setColor(map&&(m.mask&(1<<i))!=0?LIME:FAINT);c.drawArc(circle,-90+i*22.5f,15.2f,false,p);
            }
            if(map&&m.sector>=0){double a=Math.toRadians(-90+(m.sector+.33)*22.5);p.setStyle(Paint.Style.FILL);p.setColor(PAPER);
                c.drawCircle(cx+(float)(r*.69*Math.cos(a)),cy+(float)(r*.69*Math.sin(a)),d(1.8f),p);}
            p.setColor(PAPER);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(d(1.5f));
            float e=d(4);c.drawLine(cx-e,cy,cx+e,cy,p);c.drawLine(cx,cy-e,cx,cy+e,p);
        }else{
            float k=d(5);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(d(.8f));p.setColor(FAINT);
            for(int i=1;i<5;i++){float x=k+i*(w-2*k)/5,y=k+i*(h-2*k)/5;
                c.drawLine(x,k,x,h-k,p);c.drawLine(k,y,w-k,y,p);}
            if(m==null||m.position==null)return;
            float minX=m.position[0],maxX=minX,minZ=m.position[1],maxZ=minZ;
            for(int j=0;j<m.path.length;j+=2){minX=Math.min(minX,m.path[j]);maxX=Math.max(maxX,m.path[j]);minZ=Math.min(minZ,m.path[j+1]);maxZ=Math.max(maxZ,m.path[j+1]);}
            float scale=Math.min(w-2*k,h-2*k)/Math.max(.7f,Math.max(maxX-minX,maxZ-minZ));float ox=cx-scale*(minX+maxX)/2,oz=cy-scale*(minZ+maxZ)/2;
            p.setColor(LIME);p.setStrokeWidth(d(1.8f));float lastx=0,lasty=0;
            for(int j=0;j<m.path.length;j+=2){float x=ox+m.path[j]*scale,y=oz+m.path[j+1]*scale;
                if(j>0)c.drawLine(lastx,lasty,x,y,p);lastx=x;lasty=y;}
            float x=ox+m.position[0]*scale,y=oz+m.position[1]*scale;p.setStyle(Paint.Style.FILL);c.drawCircle(x,y,d(3),p);
        }
    }
}
