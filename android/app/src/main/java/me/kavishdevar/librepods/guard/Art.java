// SPDX-License-Identifier: GPL-3.0-or-later
// LibrePods Guard local additions, 2026-12-30.
package me.kavishdevar.librepods.guard;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import me.kavishdevar.librepods.R;

/** The case sheet uses the same three product images as LibrePods. */
final class Art {
    static int dp(Context c,float v){return Math.round(v*c.getResources().getDisplayMetrics().density);}
    static final class Pods extends View {
        static final float WIDTH=348, HEIGHT=224;
        private static final int INK=0xff19191c, SECONDARY=0xff747479;
        private static final String[] NAMES={"左耳","右耳","充电盒"};
        private static final int[] DRAW={R.drawable.airpods_5_left,R.drawable.airpods_5_right,R.drawable.airpods_5_case};
        private final Bitmap[] images=new Bitmap[3];
        private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        private final Typeface font=Typeface.create("sans-serif",Typeface.NORMAL);
        private final Typeface medium=Typeface.create("sans-serif-medium",Typeface.NORMAL);
        private final RectF rect=new RectF();
        private final Path bolt=new Path();
        private final RadialGradient shadow=new RadialGradient(0,0,1,0x24192030,0x00192030,Shader.TileMode.CLAMP);
        private Logic.Battery data;
        Pods(Context c){
            super(c);
            BitmapFactory.Options opts=new BitmapFactory.Options();opts.inScaled=false;
            for(int i=0;i<3;i++)images[i]=BitmapFactory.decodeResource(getResources(),DRAW[i],opts);
            bolt.moveTo(1,-5.6f);bolt.lineTo(-3.7f,0.5f);bolt.lineTo(-0.6f,0.5f);
            bolt.lineTo(-1.7f,5.4f);bolt.lineTo(3.7f,-1.1f);bolt.lineTo(.6f,-1.1f);bolt.close();
            setContentDescription("AirPods 5");
        }
        void update(Logic.Battery next){
            if(next==data||next!=null&&next.same(data))return;
            data=next;
            setContentDescription("AirPods 5"+(data==null?"":"，"+data.shortText()));invalidate();
        }
        void fill(int color){pen.setStyle(Paint.Style.FILL);pen.setShader(null);pen.setColor(color);}
        void type(int color,float size,Typeface face){
            fill(color);pen.setTypeface(face);pen.setTextSize(size);pen.setTextAlign(Paint.Align.CENTER);
        }
        void product(Canvas c,int i,float x){
            Bitmap image=images[i];if(image==null)return;
            boolean isCase=i==2;
            float h=isCase?72:82;
            float w=h*image.getWidth()/image.getHeight();
            float cy=isCase?102:99;
            c.save();c.translate(x,146);c.scale(isCase?40:24,isCase?4:3.7f);
            fill(Color.BLACK);pen.setShader(shadow);c.drawCircle(0,0,1,pen);c.restore();
            c.save();c.translate(x,cy);
            if(!isCase)c.rotate(i==0?9f:-9f);
            rect.set(-w/2,-h/2,w/2,h/2);fill(Color.WHITE);
            c.drawBitmap(image,null,rect,pen);c.restore();
        }
        void meter(Canvas c,int level,boolean charging,float x,float y){
            c.save();c.translate(x,y);
            int color=level<=15&&!charging?0xffdf463d:0xff2cbd61;
            fill(0xffa2a5a7);pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(1f);
            c.drawRoundRect(0,-5,21,5,3,3,pen);
            fill(0xffa2a5a7);c.drawRoundRect(22.4f,-2.2f,23.9f,2.2f,1,1,pen);
            if(level>0){
                fill(color);float width=Math.max(.8f,18.2f*level/100f);
                c.drawRoundRect(1.4f,-3.6f,1.4f+width,3.6f,1.65f,1.65f,pen);
            }
            if(charging){c.translate(10.5f,0);c.scale(.82f,.82f);fill(level>62?Color.WHITE:INK);c.drawPath(bolt,pen);}
            c.restore();
        }
        @Override protected void onDraw(Canvas c){
            if(getWidth()==0||getHeight()==0)return;
            c.save();c.scale(getWidth()/WIDTH,getHeight()/HEIGHT);
            type(INK,20,medium);c.drawText("AirPods 5",174,35,pen);
            for(int i=0;i<3;i++){
                float x=68+106*i;
                product(c,i,x);
                type(SECONDARY,12.5f,font);c.drawText(NAMES[i],x,170,pen);
                int n=data==null?-1:i==0?data.l:i==1?data.r:data.c;
                boolean charging=data!=null&&(i==2?data.power:(data.mask&(1<<i))!=0);
                type(INK,17,medium);
                if(n<0||n>100){c.drawText("—",x,195,pen);continue;}
                String s=Logic.pct(n);
                float label=pen.measureText(s);
                c.drawText(s,x-15,195,pen);
                meter(c,n,charging,x+label/2-9,189);
            }
            c.restore();
        }
    }
}
