package com.wechattodo.assistant;

import android.app.Activity;
import android.content.*;
import android.os.Bundle;
import android.speech.RecognizerIntent;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.time.*;
import static com.wechattodo.assistant.ThemeUi.*;

/** Speech is provided by the user's recognizer or IME. No recording or background listening. */
public final class VoiceActivity extends Activity {
    static final int INPUT=735;
    private EditText field;
    private TextView hint;
    private String mode;

    static void button(Activity a,PageHeader header,String mode){
        ImageButton mic=new ImageButton(a);
        mic.setImageResource(R.drawable.ic_voice);
        mic.setContentDescription("语音输入");
        mic.setBackgroundColor(0);
        mic.setOnClickListener(v->a.startActivityForResult(new Intent(a,VoiceActivity.class).putExtra("type",mode),INPUT));
        header.addView(mic,dp(a,48),dp(a,48));
    }

    static VoiceDraft read(Intent i){
        return VoiceDraft.parse(i.getStringExtra("speech"),i.getStringExtra("type"),
                Instant.ofEpochMilli(i.getLongExtra("reference",System.currentTimeMillis())).atZone(ZoneId.systemDefault()));
    }

    private TextView label(String value){
        TextView t=new TextView(this);t.setText(value);t.setTextColor(INK);t.setTextSize(16);return t;
    }

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        mode=getIntent().getStringExtra("type");
        ScrollView scroll=new ScrollView(this);scroll.setBackgroundColor(SoftSurface.BG);
        LinearLayout page=new LinearLayout(this);page.setOrientation(LinearLayout.VERTICAL);
        int p=dp(this,20);page.setPadding(p,p,p,p);scroll.addView(page);
        getWindow().setDecorFitsSystemWindows(false);
        scroll.setOnApplyWindowInsetsListener((v,in)->{
            var bars=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
            v.setPadding(bars.left,bars.top,bars.right,bars.bottom);return in;
        });
        PageHeader header=new PageHeader(this);addBack(header,"返回",this::finish);
        TextView title=label("语音输入");title.setTextSize(21);title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        header.title(title);page.addView(header,-1,dp(this,52));
        hint=label("可修改识别文字，核对后再保存");hint.setPadding(0,p,0,p);page.addView(hint);
        field=new EditText(this);field.setId(android.R.id.edit);field.setMinLines(4);field.setGravity(Gravity.TOP);
        field.setHint(switch(mode==null?"":mode){
            case "NOTES"->"说出想记录的内容";
            case "TIMER"->"午休倒计时 25 分钟";
            case "REPEAT"->"每周一早上九点提醒我开会";
            default->"明天早上八点提醒我拿快递";
        });
        ThemeUi.field(field);page.addView(field,-1,-2);
        TextView next=label("核对内容");ThemeUi.button(next,true);next.setOnClickListener(v->review());
        var lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=p;page.addView(next,lp);
        Intent speech=new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE,"zh-CN")
                .putExtra(RecognizerIntent.EXTRA_PROMPT,field.getHint().toString());
        setContentView(scroll);
        if(speech.resolveActivity(getPackageManager())==null){keyboard();return;}
        TextView retry=label("重新说");retry.setGravity(Gravity.CENTER);retry.setTextColor(GREEN);
        retry.setOnClickListener(v->{try{startActivityForResult(speech,1);}catch(ActivityNotFoundException|SecurityException e){keyboard();}});
        page.addView(retry,-1,dp(this,52));
        if(state==null)retry.performClick();
    }

    private void keyboard(){
        hint.setText("请点输入法上的麦克风说话，也可以打字。核对后再保存。");
        field.requestFocus();
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE|WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        field.post(()->getSystemService(InputMethodManager.class).showSoftInput(field,InputMethodManager.SHOW_IMPLICIT));
    }

    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        var words=data==null?null:data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        if(result!=RESULT_OK||words==null||words.isEmpty()||words.get(0)==null||words.get(0).isBlank()){keyboard();return;}
        field.setText(words.get(0));review();
    }

    private void review(){
        String raw=field.getText().toString().strip();
        if(raw.isEmpty()){field.setError("请先说话或输入文字");return;}
        if(raw.length()>32000){field.setError("内容过长，请分段输入");return;}
        Intent i=new Intent().putExtra("speech",raw).putExtra("type",mode).putExtra("reference",System.currentTimeMillis());
        VoiceDraft d=read(i);
        if(!d.warning.isEmpty())Toast.makeText(this,d.warning,Toast.LENGTH_LONG).show();
        if(mode!=null)setResult(RESULT_OK,i);
        else{
            boolean plan=d.type.equals("TIMER")||d.type.equals("REPEAT");
            i.setClass(this,plan?PlanActivity.class:NotesActivity.class);
            i.putExtra("mode",d.type.equals("TIMER")?"newTimer":"repeat").putExtra("create",d.type);
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_FORWARD_RESULT));
        }
        finish();
    }
}
