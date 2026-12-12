package com.wechattodo.assistant;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.view.*;
import android.widget.*;
import java.time.ZonedDateTime;
import java.util.function.Consumer;
import static com.wechattodo.assistant.ThemeUi.*;

final class VoiceInput {
    private static final int REQUEST=735;
    private final Activity a;
    private Session current;
    VoiceInput(Activity activity){a=activity;}

    /** Shared footer above navigation. Existing records keep their single save button. */
    void addActions(LinearLayout parent,String mode,TextView primary,int inset,int bottom,Consumer<VoiceDraft> result){
        LinearLayout row=new LinearLayout(a);
        row.setGravity(Gravity.CENTER);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        row.setPadding(dp(a,inset),0,dp(a,inset),dp(a,bottom));
        if(mode!=null){
            TextView preview=new TextView(a);
            TextView mic=new TextView(a){
                @Override public boolean onTouchEvent(MotionEvent event){
                    TextView mic=this;
                    int action=event.getActionMasked();
                    if(action==MotionEvent.ACTION_DOWN){
                        if(current==null)begin(new Session(mic,primary,preview,mode,result),
                                event.getPointerId(0),event.getRawY());
                        return true;
                    }
                    Session s=current;
                    if(s==null||s.mic!=mic||s.stop)return true;
                    int index=event.findPointerIndex(s.pointer);
                    if(action==MotionEvent.ACTION_CANCEL||index<0){cancel();return true;}
                    boolean discard=event.getRawY(index)<s.startY-dp(a,72);
                    if(action==MotionEvent.ACTION_MOVE){
                        mic.setText(discard?"松开取消":"松开结束");
                    }else if((action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_POINTER_UP)
                            &&event.getActionIndex()==index){
                        if(discard)cancel();
                        else performClick();
                    }
                    return true;
                }
                @Override public boolean performClick(){
                    super.performClick();
                    // Accessibility activation has no corresponding finger-up event.
                    if(current==null){
                        begin(new Session(this,primary,preview,mode,result),-1,0);
                        if(current!=null)setText("结束听写");
                    }else if(current.mic==this&&!current.stop)finish(current);
                    return true;
                }
            };
            mic.setText(R.string.voice_input);
            ThemeUi.button(mic,false);
            mic.setTextColor(GREEN);
            ThemeUi.buttonIcon(mic,R.drawable.ic_voice);
            preview.setGravity(Gravity.CENTER);
            preview.setTextColor(INK);
            preview.setMaxLines(2);
            preview.setVisibility(View.GONE);
            parent.addView(preview,-1,-2);
            mic.setClickable(true);
            mic.setFocusable(true);
            mic.setOnKeyListener((v,key,event)->{
                if(key!=KeyEvent.KEYCODE_ENTER&&key!=KeyEvent.KEYCODE_DPAD_CENTER
                        &&key!=KeyEvent.KEYCODE_SPACE)return false;
                if(event.getAction()==KeyEvent.ACTION_DOWN&&event.getRepeatCount()==0&&current==null)
                    begin(new Session(mic,primary,preview,mode,result),-1,0);
                if(event.getAction()==KeyEvent.ACTION_UP&&current!=null&&current.mic==mic)
                    finish(current);
                return true;
            });
            mic.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
                public void onViewAttachedToWindow(View v){}
                public void onViewDetachedFromWindow(View v){
                    if(current!=null&&current.mic==mic)cancel();
                }
            });
            row.addView(mic,new LinearLayout.LayoutParams(0,-2,1));
            row.addView(new Space(a),dp(a,16),1);
            row.addView(primary,new LinearLayout.LayoutParams(0,-2,1));
        }else{
            row.addView(primary,dp(a,132),-2);
        }
        parent.addView(row,-1,-2);
    }

    private final class Session {
        final TextView mic,primary,preview;
        final CharSequence idle;
        final String mode;
        final Consumer<VoiceDraft> result;
        int pointer;
        float startY;
        volatile boolean stop,cancelled;
        Session(TextView mic,TextView primary,TextView preview,String mode,Consumer<VoiceDraft> result){
            this.mic=mic;this.primary=primary;this.preview=preview;this.mode=mode;this.result=result;
            idle=mic.getText();
        }
        void show(String text){
            a.runOnUiThread(()->{
                if(current==this&&!stop)preview.setText(text);
            });
        }
        void run(){
            String words=null,error=null;
            try{
                words=LocalDictation.listen(a.getApplicationContext(),()->stop,()->cancelled,this::show);
            }catch(RuntimeException|LinkageError e){
                error="无法使用语音输入，请检查麦克风是否可用";
            }
            String text=words,message=error;
            a.runOnUiThread(()->{
                if(current!=this)return;
                cancel();
                if(message!=null){toast(message);return;}
                if(text==null||text.isBlank()){toast("没听清，请再说一次");return;}
                VoiceDraft draft=VoiceDraft.parse(text,mode,ZonedDateTime.now());
                if(!draft.warning.isEmpty())toast(draft.warning);
                result.accept(draft);
            });
        }
    }

    private void toast(String text){Toast.makeText(a,text,Toast.LENGTH_SHORT).show();}

    private void finish(Session s){
        s.stop=true;
        s.mic.setPressed(false);
        s.mic.setText("识别中…");
        s.preview.setText("正在整理文字…");
    }

    private void begin(Session s,int pointer,float startY){
        if(a.checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            a.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},REQUEST);
            return;
        }
        current=s;
        s.pointer=pointer;
        s.startY=startY;
        s.mic.setPressed(true);
        s.primary.setEnabled(false);
        s.primary.setAlpha(.5f);
        s.preview.setVisibility(View.VISIBLE);
        s.preview.setText("正在准备麦克风…");
        s.mic.setText("松开结束");
        new Thread(s::run,"local-dictation").start();
    }

    void permission(int code,int[] results){
        if(code!=REQUEST)return;
        // The permission dialog interrupted the press. Never start capturing on grant.
        if(results.length>0&&results[0]==PackageManager.PERMISSION_GRANTED)toast("已允许，请重新按住说话");
        else toast("语音输入需要麦克风权限，可在系统设置中开启");
    }

    void cancel(){
        Session s=current;
        current=null;
        if(s==null)return;
        s.cancelled=true;
        s.stop=true;
        s.preview.setVisibility(View.GONE);
        s.preview.setText("");
        s.primary.setEnabled(true);
        s.primary.setAlpha(1f);
        s.mic.setPressed(false);
        s.mic.setText(s.idle);
    }
}
