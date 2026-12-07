package com.wechattodo.assistant;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.view.*;
import android.widget.*;
import static com.wechattodo.assistant.ThemeUi.dp;

/** Measure the title against equal side gutters, including when only one action is present. */
final class PageHeader extends LinearLayout {
    private View center;
    PageHeader(Context c){super(c);setClipChildren(false);setClipToPadding(false);}
    void title(View v){center=v;addView(v,-2,-2);v.setAccessibilityHeading(true);}
    static void icon(TextView t,int res){
        Drawable d=res==0?null:t.getContext().getDrawable(res);
        if(res==R.drawable.ic_nav_settings && d!=null)d.mutate().setTint(SoftSurface.INK);
        if(d!=null){int size=Math.round(t.getTextSize()*(res==R.drawable.home_repeat?1.24f:1.12f));d.setBounds(0,0,size,size);}
        t.setCompoundDrawablePadding(dp(t.getContext(),7));t.setCompoundDrawables(d,null,null,null);
    }
    @Override protected void onMeasure(int ws,int hs){
        int w=MeasureSpec.getSize(ws),pad=getPaddingLeft()+getPaddingRight(),left=0,right=0,h=dp(getContext(),50);
        for(int i=0;i<getChildCount();i++){
            View v=getChildAt(i);if(v==center||v.getVisibility()==GONE)continue;
            measureChild(v,ws,hs);
            if(i<indexOfChild(center))left+=v.getMeasuredWidth();else right+=v.getMeasuredWidth();
            h=Math.max(h,v.getMeasuredHeight());
        }
        int room=Math.max(0,w-pad-2*Math.max(left,right)-dp(getContext(),8));
        center.measure(MeasureSpec.makeMeasureSpec(room,MeasureSpec.AT_MOST),MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
        setMeasuredDimension(w,resolveSize(Math.max(h,center.getMeasuredHeight())+getPaddingTop()+getPaddingBottom(),hs));
    }
    @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
        int left=getPaddingLeft(),right=getWidth()-getPaddingRight();
        for(int i=0;i<getChildCount();i++){
            View v=getChildAt(i);if(v.getVisibility()==GONE)continue;
            int w=v.getMeasuredWidth(),h=v.getMeasuredHeight(),y=getPaddingTop()+(getHeight()-getPaddingTop()-getPaddingBottom()-h)/2;
            int x;if(v==center)x=(getWidth()-w)/2;else if(i<indexOfChild(center)){x=left;left+=w;}else{x=right-w;right-=w;}
            v.layout(x,y,x+w,y+h);
        }
    }
}
