package com.wechattodo.assistant;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;

// Stretch only the straight edges of a shared shadow. The opaque face is drawn separately.
final class SoftSurface extends Drawable {
    static final int BG=0xffedf0ed, INK=0xff4a4d50;
    private static final int FACE_LIGHT = 0xfff4f7f3, FACE_DARK = 0xffe8ece9;

    static GradientDrawable raisedFace() {
        return new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{FACE_LIGHT, FACE_DARK});
    }

    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box=new RectF();
    private final float scale, radius;
    private final boolean inset;
    private Shader surface;
    private Path inputFace, inputOutside;
    private final Rect tile = new Rect();
    private final boolean button, primary;
    private record Key(float scale, float radius, boolean button) {}
    private final Key key;
    private static final android.util.LruCache<Key, Bitmap> shadows =
            new android.util.LruCache<Key, Bitmap>(1024 * 1024) {
                @Override protected int sizeOf(Key k, Bitmap bitmap) { return bitmap.getAllocationByteCount(); }
            };

    SoftSurface(View v, int corner, boolean recessed) {
        this(v,corner,recessed,false,false);
    }
    static SoftSurface input(View v, int corner) {
        var field = new SoftSurface(v, corner, true);
        field.inputFace = new Path();
        field.inputOutside = new Path();
        return field;
    }
    static SoftSurface button(View v,int corner,boolean primary,boolean pressed) {
        return new SoftSurface(v,corner,pressed,true,primary);
    }
    private SoftSurface(View v,int corner,boolean recessed,boolean button,boolean primary) {
        this.button=button;
        this.primary=primary;
        scale=v.getResources().getDisplayMetrics().density;
        radius=corner*scale;
        inset=recessed;
        key=new Key(scale,radius,button);
    }
    @Override protected void onBoundsChange(Rect b) {
        if (inputFace != null) {
            box.set(b);
            inputFace.rewind();
            inputFace.addRoundRect(box, radius, radius, Path.Direction.CW);
            inputOutside.rewind();
            inputOutside.setFillType(Path.FillType.EVEN_ODD);
            box.inset(-12 * scale, -12 * scale);
            inputOutside.addRect(box, Path.Direction.CW);
            inputOutside.addPath(inputFace);
            return;
        }
        if(button) {
            int light=primary?0xffc0ce85:0xfff5f8f5, dark=primary?0xffa4b75b:0xffe8ede9;
            surface=new LinearGradient(b.left,b.top,b.right,b.bottom,
                    inset?dark:light,inset?light:dark,Shader.TileMode.CLAMP);
            return;
        }
        surface=new LinearGradient(b.left,b.top,b.right,b.bottom,
                inset?0xffc4cec6:FACE_LIGHT,inset?0xffffffff:FACE_DARK,Shader.TileMode.CLAMP);
    }
    @Override public void draw(Canvas canvas) {
        if (inputFace != null) {
            // Only the shadows cast inward from outside the field are visible.
            int save = canvas.save();
            canvas.clipPath(inputFace);
            canvas.drawColor(BG);
            paint.setColor(BG);
            paint.setShadowLayer(4 * scale, -2 * scale, -2 * scale, 0xe6ffffff);
            canvas.drawPath(inputOutside, paint);
            paint.setShadowLayer(4 * scale, 2 * scale, 2 * scale, 0x48586860);
            canvas.drawPath(inputOutside, paint);
            paint.clearShadowLayer();
            canvas.restoreToCount(save);
            return;
        }
        if(!inset) drawShadow(canvas);
        paint.setShader(surface);
        layer(canvas,0,0,0,Color.WHITE);
        paint.setShader(null);
        if(!button && inset) {
            for(int i=1;i<=6;i++) layer(canvas,i*.22f,i*.22f,i*.65f,0x52edf0ed);
        }
    }
    private void drawShadow(Canvas c) {
        Rect b=getBounds();
        // Shadows are soft. Cap their sampling density at 2 px/dp even on 4K displays.
        // Text, icons and the actual card face still render at native resolution.
        int step=Math.max(1,(int)Math.ceil(scale/2f));
        int margin=(int)Math.ceil(14*scale/step);
        int cap=(int)Math.ceil((radius+(button?2:6)*scale)/step);
        int pad=margin*step, corner=cap*step;
        int edge=margin+cap, side=2*edge+1;
        if(b.width()<=2*corner || b.height()<=2*corner || side>320) {
            shadowLayers(c,b);
            return;
        }
        Bitmap bitmap=shadows.get(key);
        if(bitmap==null) {
            bitmap=Bitmap.createBitmap(side,side,Bitmap.Config.ARGB_8888);
            Canvas buffer=new Canvas(bitmap);
            buffer.scale(1f/step,1f/step);
            shadowLayers(buffer,new Rect(pad,pad,side*step-pad,side*step-pad));
            shadows.put(key,bitmap);
        }
        paint.setColor(Color.WHITE);
        paint.setFilterBitmap(true);
        // Draw only the perimeter. The opaque face covers the centre.
        for(int y=0;y<3;y++) for(int x=0;x<3;x++) {
            if(x==1 && y==1) continue;
            tile.set(cut(x,0,side,edge),cut(y,0,side,edge),
                    cut(x+1,0,side,edge),cut(y+1,0,side,edge));
            int l=b.left-pad, t=b.top-pad, r=b.right+pad, bottom=b.bottom+pad;
            int border=pad+corner;
            box.set(cut(x,l,r,border),cut(y,t,bottom,border),
                    cut(x+1,l,r,border),cut(y+1,t,bottom,border));
            c.drawBitmap(bitmap,tile,box,paint);
        }
    }
    private static int cut(int index,int start,int end,int border) {
        return switch(index) {
            case 0 -> start;
            case 1 -> start+border;
            case 2 -> end-border;
            default -> end;
        };
    }
    private void shadowLayers(Canvas c,Rect bounds) {
        // Blur only on the small cached software tile. The button face stays native resolution.
        if(button && !c.isHardwareAccelerated()) {
            box.set(bounds);
            paint.setColor(BG);
            paint.setShadowLayer(7*scale,-4*scale,-4*scale,0xf5ffffff);
            c.drawRoundRect(box,radius,radius,paint);
            paint.setShadowLayer(7*scale,4*scale,6*scale,0x8092a39a);
            c.drawRoundRect(box,radius,radius,paint);
            paint.clearShadowLayer();
            return;
        }
        for(int i=9;i>=1;i--) {
            float f=i/9f;
            layer(c,bounds,-i*.48f,-i*.48f,-i*.64f,0x16ffffff);
            layer(c,bounds,i*.56f,i*.76f,-i*.65f,Color.argb((int)(16-10*f),120,138,129));
        }
    }
    private void layer(Canvas c,float x,float y,float pad,int color) {
        layer(c,getBounds(),x,y,pad,color);
    }
    private void layer(Canvas c,Rect bounds,float x,float y,float pad,int color) {
        box.set(bounds);
        box.offset(x*scale,y*scale);
        box.inset(pad*scale,pad*scale);
        paint.setColor(color);
        float r=Math.max(0,radius-pad*scale);
        c.drawRoundRect(box,r,r,paint);
    }
    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(ColorFilter filter) {paint.setColorFilter(filter);}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}
