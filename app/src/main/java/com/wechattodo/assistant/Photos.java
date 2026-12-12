package com.wechattodo.assistant;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.view.*;
import android.widget.*;
import java.util.*;
import static com.wechattodo.assistant.ThemeUi.*;

final class Photos {
    static final int PICK=751,CAMERA=752,LIMIT=9;
    private static final Handler main=new Handler(Looper.getMainLooper());
    private static final int FLAGS=Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
    private final List<String> ids=new ArrayList<>();
    private final Set<String> staged=new HashSet<>();
    private boolean loaded,busy,closed;
    private Uri camera;
    private Activity activity;
    private LinearLayout row, shortcut;
    private TextView photoCount;
    private Runnable changed;
    private Dialog dialog;
    private boolean editable;

    private static void toast(Context c,String s){Toast.makeText(c,s,Toast.LENGTH_SHORT).show();}
    private int dp(int n){return ThemeUi.dp(activity,n);}
    private static GradientDrawable background(int color,int radius){
        GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(radius);return g;
    }
    private TextView button(String text,int size,Runnable click){
        TextView v=new TextView(activity);v.setText(text);v.setTextSize(size);v.setTextColor(INK);
        v.setGravity(Gravity.CENTER);v.setIncludeFontPadding(false);v.setOnClickListener(x->click.run());return v;
    }
    View strip(Activity a,String owner,Runnable onChange){
        PhotoStore.start(a);
        if(!loaded){if(owner!=null)ids.addAll(PhotoStore.ids(a,owner));loaded=true;}
        activity=a;changed=onChange;editable=onChange!=null;
        HorizontalScrollView scroll=new HorizontalScrollView(a);
        scroll.setHorizontalScrollBarEnabled(false);
        row=new LinearLayout(a);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(0,dp(8),0,dp(8));
        scroll.addView(row);draw();return scroll;
    }
    View shortcut(PageHeader header){
        shortcut=new LinearLayout(activity);
        shortcut.setGravity(Gravity.CENTER);
        shortcut.setVisibility(View.INVISIBLE);
        ImageView icon=new ImageView(activity);
        icon.setImageResource(R.drawable.ic_editor_photo);
        shortcut.addView(icon,dp(23),dp(23));
        photoCount=new TextView(activity);
        photoCount.setTextSize(13);
        photoCount.setTextColor(GREEN);
        shortcut.addView(photoCount);
        shortcut.setOnClickListener(v->choose(true));
        header.addView(shortcut,dp(48),dp(48));
        updateShortcut();
        return shortcut;
    }
    private void updateShortcut(){
        if(shortcut==null)return;
        photoCount.setText(ids.isEmpty()?"":" "+ids.size());
        shortcut.setContentDescription(ids.isEmpty()?"添加图片":"管理图片，已添加"+ids.size()+"张");
    }
    void detach(){
        shortcut=null;photoCount=null;
        if(dialog!=null)dialog.dismiss();
        dialog=null;activity=null;row=null;changed=null;
    }
    void close(Context c){
        detach();closed=true;
        for(String id:staged)PhotoStore.discard(c,id);
        staged.clear();
    }
    boolean ready(Context c){
        if(busy)toast(c,"图片正在处理，请稍候");
        return !busy;
    }
    boolean save(Context c,String owner){
        try{PhotoStore.save(c,owner,ids);staged.clear();return true;}
        catch(RuntimeException e){toast(c,"图片保存失败，请检查存储空间后重试");return false;}
    }
    List<String> snapshot(){return List.copyOf(ids);}
    boolean importing(){return busy;}
    boolean empty(){return ids.isEmpty();}
    private void draw(){
        if(row==null)return;
        updateShortcut();
        row.removeAllViews();
        for(String id:ids){
            FrameLayout box=new FrameLayout(activity);
            ImageView image=new ImageView(activity);
            image.setContentDescription("查看图片 "+(ids.indexOf(id)+1));
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setBackground(background(0xffdce4dd,dp(13)));image.setClipToOutline(true);
            image.setOnClickListener(v->preview(ids.indexOf(id)));
            box.addView(image,dp(66),dp(66));load(image,id,true);
            if(editable){
                TextView cross=button("×",17,()->remove(id));
                cross.setTextColor(Color.WHITE);cross.setContentDescription("移除图片 "+(ids.indexOf(id)+1));
                cross.setBackground(background(0xcc303833,dp(12)));
                var lp=new FrameLayout.LayoutParams(dp(22),dp(22),Gravity.TOP|Gravity.END);
                lp.setMargins(0,dp(3),dp(3),0);box.addView(cross,lp);
                box.post(()->{Rect r=new Rect();cross.getHitRect(r);r.inset(-dp(7),-dp(7));box.setTouchDelegate(new TouchDelegate(r,cross));});
            }
            var lp=new LinearLayout.LayoutParams(dp(66),dp(66));lp.rightMargin=dp(10);row.addView(box,lp);
        }
        if(editable&&(ids.size()<LIMIT||busy)){
            TextView plus=button(busy?"…":"＋",25,()->choose(false));
            plus.setContentDescription("添加图片");plus.setTextColor(GREEN);
            GradientDrawable g=background(Color.TRANSPARENT,dp(13));
            g.setStroke(Math.max(1,dp(1)),0xff94a69c,dp(4),dp(3));plus.setBackground(g);
            plus.setLayerType(View.LAYER_TYPE_SOFTWARE,null);row.addView(plus,dp(66),dp(66));
        }
    }
    private void remove(String id){
        if(dialog!=null)dialog.dismiss();
        ids.remove(id);if(staged.remove(id))PhotoStore.discard(activity,id);
        changed.run();draw();
    }
    private static void load(ImageView image,String id,boolean small){
        Context c=image.getContext().getApplicationContext();
        image.setTag(id);image.setImageDrawable(null);
        PhotoStore.io.execute(()->{
            try{
                Bitmap bitmap=PhotoStore.load(c,id,small);
                main.post(()->{if(id.equals(image.getTag()))image.setImageBitmap(bitmap);});
            }catch(Exception e){main.post(()->{if(id.equals(image.getTag()))image.setImageResource(android.R.drawable.ic_dialog_alert);});}
        });
    }
    private void choose(boolean compact){
        if(busy)return;
        View focused=activity.getCurrentFocus();
        if(focused!=null)focused.clearFocus();
        activity.getWindow().getInsetsController().hide(WindowInsets.Type.ime());
        Dialog d=dialog=new Dialog(activity);d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout l=new LinearLayout(activity);l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(background(SoftSurface.BG,dp(24)));l.setPadding(dp(18),dp(10),dp(18),dp(12));
        boolean manage=compact&&!ids.isEmpty();
        TextView heading=button(manage?"管理图片":"添加图片",19,()->{});heading.setTypeface(Typeface.DEFAULT_BOLD);l.addView(heading,-1,dp(52));
        if(manage)l.addView(button("查看图片（"+ids.size()+"）",17,()->{d.dismiss();preview(0);}),-1,dp(54));
        if(ids.size()<LIMIT){
            l.addView(button("从相册选择",17,()->{d.dismiss();pick();}),-1,dp(54));
            l.addView(button("拍照",17,()->{d.dismiss();capture();}),-1,dp(54));
        }
        l.addView(button("取消",17,d::dismiss),-1,dp(54));
        d.setContentView(l);d.show();Window w=d.getWindow();w.setBackgroundDrawable(new ColorDrawable(0));
        w.setGravity(Gravity.BOTTOM);var attr=w.getAttributes();attr.y=dp(22);w.setAttributes(attr);
        w.setLayout(Math.min(dp(420),activity.getResources().getDisplayMetrics().widthPixels-dp(40)),-2);
    }
    private void pick(){
        int left=LIMIT-ids.size();
        Intent i=new Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*");
        if(left>1)i.putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX,Math.min(left,MediaStore.getPickImagesMaxLimit()));
        try{activity.startActivityForResult(i,PICK);}
        catch(ActivityNotFoundException|SecurityException e){
            try{activity.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*")
                    .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_ALLOW_MULTIPLE,left>1),PICK);}
            catch(ActivityNotFoundException|SecurityException missing){toast(activity,"无法打开相册");}
        }
    }
    private void capture(){
        camera=Uri.parse("content://"+activity.getPackageName()+".capture/"+UUID.randomUUID()+".jpg");
        try{
            if(!CaptureProvider.file(activity,camera).createNewFile())throw new java.io.IOException();
            Intent i=new Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT,camera).addFlags(FLAGS);
            i.setClipData(ClipData.newRawUri("照片",camera));activity.startActivityForResult(i,CAMERA);
        }catch(Exception e){cleanCamera(activity,camera);camera=null;toast(activity,"无法打开相机");}
    }
    private static void cleanCamera(Context c,Uri uri){
        if(uri==null)return;
        c.revokeUriPermission(uri,FLAGS);
        try{CaptureProvider.file(c,uri).delete();}catch(java.io.IOException ignored){}
    }
    void result(Activity a,int request,int result,Intent data){
        Context c=a.getApplicationContext();
        Uri shot=request==CAMERA?camera:null;camera=null;
        if(result!=Activity.RESULT_OK){cleanCamera(c,shot);return;}
        Set<Uri> selected=new LinkedHashSet<>();
        if(shot!=null)selected.add(shot);
        else if(request==PICK&&data!=null){
            if(data.getData()!=null)selected.add(data.getData());
            ClipData clip=data.getClipData();
            if(clip!=null)for(int i=0;i<clip.getItemCount();i++)selected.add(clip.getItemAt(i).getUri());
        }
        selected.remove(null);
        int limit=LIMIT-ids.size();
        if(selected.size()>limit)toast(c,"每条最多添加 9 张图片");
        if(selected.isEmpty()){toast(c,"未读取到图片");return;}
        busy=true;draw();
        PhotoStore.io.execute(()->{
            List<String> added=new ArrayList<>();
            for(Uri uri:new ArrayList<>(selected).subList(0,Math.min(limit,selected.size()))){
                try{added.add(PhotoStore.copy(c,uri));}catch(Exception e){main.post(()->toast(c,"有图片无法读取，请重新选择"));}
            }
            cleanCamera(c,shot);
            main.post(()->{
                busy=false;
                if(closed){for(String id:added)PhotoStore.discard(c,id);return;}
                staged.addAll(added);ids.addAll(added);
                if(changed!=null&&!added.isEmpty())changed.run();
                draw();
                if(row!=null){HorizontalScrollView scroll=(HorizontalScrollView)row.getParent();scroll.post(()->scroll.fullScroll(View.FOCUS_RIGHT));}
            });
        });
    }
    private void preview(int initial){
        if(initial<0)return;
        Dialog d=dialog=new Dialog(activity,android.R.style.Theme_Material_NoActionBar);
        d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout root=new LinearLayout(activity);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(0xff222826);
        root.setOnApplyWindowInsetsListener((v,in)->{var b=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());v.setPadding(b.left,b.top,b.right,b.bottom);return in;});
        d.getWindow().setDecorFitsSystemWindows(false);
        LinearLayout top=new LinearLayout(activity),bottom=new LinearLayout(activity);
        TextView count=button("",16,()->{});
        Zoom image=new Zoom(activity);
        int[] index={initial};
        Runnable show=()->{count.setText(String.format(Locale.ROOT,"%d / %d",index[0]+1,ids.size()));image.reset();load(image,ids.get(index[0]),false);};
        Runnable prev=()->{if(index[0]>0){index[0]--;show.run();}};
        Runnable next=()->{if(index[0]+1<ids.size()){index[0]++;show.run();}};
        image.prev=prev;image.next=next;
        top.addView(button("×",28,d::dismiss),dp(64),dp(56));
        top.addView(count,new LinearLayout.LayoutParams(0,dp(56),1));
        top.addView(button(editable?"移除":"",15,()->{if(editable)remove(ids.get(index[0]));}),dp(64),dp(56));
        bottom.addView(button("‹",32,prev),dp(64),dp(56));bottom.addView(new Space(activity),new LinearLayout.LayoutParams(0,1,1));
        bottom.addView(button("›",32,next),dp(64),dp(56));
        for(LinearLayout bar:List.of(top,bottom))for(int i=0;i<bar.getChildCount();i++)if(bar.getChildAt(i) instanceof TextView t)t.setTextColor(Color.WHITE);
        root.addView(top);FrameLayout clip=new FrameLayout(activity);clip.addView(image,-1,-1);
        root.addView(clip,new LinearLayout.LayoutParams(-1,0,1));if(ids.size()>1)root.addView(bottom);
        d.setContentView(root);d.show();show.run();
    }
    private static final class Zoom extends ImageView {
        Runnable prev,next;
        float start,startY,x,y;boolean pinch;
        final ScaleGestureDetector scale;
        Zoom(Context c){
            super(c);setScaleType(ScaleType.FIT_CENTER);
            scale=new ScaleGestureDetector(c,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
                public boolean onScale(ScaleGestureDetector d){
                    float z=Math.max(1,Math.min(6,getScaleX()*d.getScaleFactor()));
                    setScaleX(z);setScaleY(z);move(0,0);return true;
                }
            });
        }
        void reset(){setScaleX(1);setScaleY(1);move(0,0);}
        void move(float dx,float dy){
            float w=getWidth()*(getScaleX()-1)/2,h=getHeight()*(getScaleY()-1)/2;
            setTranslationX(Math.max(-w,Math.min(w,getTranslationX()+dx)));
            setTranslationY(Math.max(-h,Math.min(h,getTranslationY()+dy)));
        }
        @Override public boolean performClick(){super.performClick();reset();return true;}
        public boolean onTouchEvent(MotionEvent e){
            scale.onTouchEvent(e);float nx=e.getRawX(),ny=e.getRawY();
            switch(e.getActionMasked()){
                case MotionEvent.ACTION_DOWN -> {start=nx;startY=ny;pinch=false;}
                case MotionEvent.ACTION_POINTER_DOWN -> pinch=true;
                case MotionEvent.ACTION_MOVE -> {if(e.getPointerCount()==1&&getScaleX()>1)move(nx-x,ny-y);}
                case MotionEvent.ACTION_UP -> {if(!pinch&&Math.hypot(nx-start,ny-startY)<ThemeUi.dp(getContext(),4))performClick();else if(!pinch&&getScaleX()==1&&Math.abs(nx-start)>ThemeUi.dp(getContext(),50)){if(nx<start)next.run();else prev.run();}}
            }
            x=nx;y=ny;return true;
        }
    }
}
