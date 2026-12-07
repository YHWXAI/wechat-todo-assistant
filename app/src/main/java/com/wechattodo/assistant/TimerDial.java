package com.wechattodo.assistant;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Clockwise depletion from 12 o'clock. Cache the raised face and its shadow. */
final class TimerDial extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bounds=new RectF();
    private Bitmap face;
    private Shader green;
    private float fraction=1;
    TimerDial(Context c){super(c);}
    void progress(float value){
        float next=Math.max(0,Math.min(1,value));
        if(getWidth()>0&&Math.abs(next-fraction)*getWidth()<0.12f&&next>0&&next<1)return;
        fraction=next;invalidate();
    }
    protected void onSizeChanged(int w,int h,int oldW,int oldH){
        if(w==0||h==0)return;
        bounds.set(0,0,w,h);float r=w/2f;
        green=new LinearGradient(0,0,w,h,0xff95a74f,0xffb4c766,Shader.TileMode.CLAMP);
        face=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);Canvas c=new Canvas(face);
        paint.setColor(0xffdce2dd);paint.setShadowLayer(.106f*r,-.072f*r,.094f*r,0x70434a32);
        c.drawCircle(r,r+.018f*r,.742f*r,paint);paint.clearShadowLayer();
        paint.setShader(new LinearGradient(0,0,w,h,new int[]{0xffffffff,0xfff1f4f1,0xffe6ece8},null,Shader.TileMode.CLAMP));
        c.drawCircle(r,r,.742f*r,paint);paint.setShader(null);
    }
    protected void onDraw(Canvas c){
        if(face==null)return;
        paint.setShader(green);c.drawArc(bounds,-90+360*(1-fraction),360*fraction,true,paint);
        paint.setShader(null);c.drawBitmap(face,0,0,paint);
    }
}
