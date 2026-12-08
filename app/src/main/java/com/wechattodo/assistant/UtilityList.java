package com.wechattodo.assistant;

import android.app.*;
import android.content.*;
import android.graphics.Typeface;

import android.view.*;
import android.widget.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import static com.wechattodo.assistant.Utilities.Item;

final class UtilityList {
    private final Activity activity;
    private final boolean repeat;
    private final LinearLayout list;

    UtilityList(Activity activity,boolean repeat,LinearLayout list){
        this.activity=activity;
        this.repeat=repeat;
        this.list=list;
    }
    int dp(int n){return ThemeUi.dp(activity,n);}
    LinearLayout box(boolean vertical){
        LinearLayout v=new LinearLayout(activity);
        v.setOrientation(vertical?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
        v.setGravity(Gravity.CENTER_VERTICAL);v.setClipChildren(false);v.setClipToPadding(false);
        return v;
    }
    void stack(LinearLayout parent,View v,int gap){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(gap);parent.addView(v,lp);
    }
    void flex(LinearLayout parent,View v){parent.addView(v,new LinearLayout.LayoutParams(0,-2,1));}
    TextView text(String s,int size,boolean bold){
        TextView t=new TextView(activity);t.setText(s);t.setTextSize(size);t.setTextColor(bold?ThemeUi.INK:0xff59665f);
        if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);return t;
    }
    TextView button(String s,boolean primary,Runnable action){
        TextView t=text(s,15,false);ThemeUi.button(t,primary);t.setGravity(Gravity.CENTER);t.setMinHeight(dp(48));
        t.setOnClickListener(v->action.run());return t;
    }
    String stamp(long at){return Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("M月d日 HH:mm"));}
    String days(int mask){
        if(mask==127)return "每天";
        if(mask==31)return "周一至周五";
        if(mask==96)return "周末";
        StringJoiner s=new StringJoiner("、");
        for(int j=0;j<7;j++)if((mask&(1<<j))!=0)s.add("周"+"一二三四五六日".charAt(j));
        return s.toString();
    }
    int render(){
        List<Item> items=Utilities.list(activity,repeat);
        if(!repeat){
            if(!activity.getSystemService(NotificationManager.class).isNotificationListenerAccessGranted(new ComponentName(activity,WeChatListener.class)))
                stack(list,button("开启通知读取",true,()->activity.startActivity(new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))),14);
        }else if(!Reminders.canNotify(activity)){
            stack(list,button("开启提醒通知",true,()->activity.startActivity(new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,activity.getPackageName()))),14);
        }else if(!activity.getSystemService(AlarmManager.class).canScheduleExactAlarms()){
            stack(list,button("允许准时提醒，避免延迟",false,()->activity.startActivity(new Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,android.net.Uri.parse("package:"+activity.getPackageName())))),0);
        }
        if(items.isEmpty()){
            TextView empty=text(repeat?"暂无固定提醒":"暂无待取快递",14,false);
            stack(list,empty,14);
        }
        for(Item i:items){
            LinearLayout card=box(true);card.setBackground(new SoftSurface(card,21,false));card.setPadding(dp(18),dp(14),dp(18),dp(16));
            if(repeat){
                stack(card,text(i.title()+PhotoStore.badge(activity,"r"+i.id()),17,true),0);
                card.setAlpha(i.enabled()?1f:.68f);
                card.setOnClickListener(v->PlanActivity.open(activity,"repeat",i.id()));
                card.setOnLongClickListener(v->{remove(i);return true;});
            }
            LinearLayout top=box(false);
            TextView title=text(repeat?i.detail():i.title(),28,true);flex(top,title);
            if(repeat){
                Switch toggle=new Switch(activity);toggle.setChecked(i.enabled());toggle.setContentDescription("开启"+i.title());
                toggle.setMinHeight(dp(48));toggle.setTrackTintList(new android.content.res.ColorStateList(new int[][]{{android.R.attr.state_checked},{}},new int[]{ThemeUi.OLIVE,0xffbdc5bf}));
                toggle.setOnCheckedChangeListener((v,on)->save(i.advance(on,System.currentTimeMillis())));top.addView(toggle);
            }else top.addView(button("复制取件码",false,()->{
                android.content.ClipData data=android.content.ClipData.newPlainText("取件码",i.title());
                android.os.PersistableBundle flags=new android.os.PersistableBundle();flags.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE,true);data.getDescription().setExtras(flags);
                activity.getSystemService(ClipboardManager.class).setPrimaryClip(data);
            }),dp(108),dp(48));
            stack(card,top,0);
            if(!repeat)stack(card,text(repeat?i.title():i.detail().isBlank()?"取件地址待补充":i.detail(),17,true),6);
            stack(card,text(repeat?i.rule().label()+"  ·  "+(i.enabled()?"下次 "+stamp(i.at()):"已暂停"):i.origin()+"  "+stamp(i.at()),14,false),6);
            if(repeat){stack(list,card,16);continue;}
            LinearLayout actions=box(false);
            flex(actions,button("编辑",false,()->edit(i)));actions.addView(new Space(activity),dp(14),1);
            flex(actions,button(repeat?"删除":"已取件",!repeat,()->remove(i)));
            stack(card,actions,16);stack(list,card,16);
        }
        return (int)items.stream().filter(Item::enabled).count();
    }
    void save(Item i){Utilities.put(activity,i);Reminders.scheduleNext(activity);TaskStore.signalChange(activity);}
    void remove(Item i){
        new ThemeUi.Builder(activity).setTitle(repeat?"删除固定提醒？":"确认已取件？")
            .setMessage(repeat?i.title()+" 将停止提醒。":"取件码 "+i.title()+" 将从待取列表移除。")
            .setNegativeButton("取消",null).setPositiveButton(repeat?"删除":"确认",(d,w)->{
                Utilities.remove(activity,i);Reminders.scheduleNext(activity);TaskStore.signalChange(activity);
            }).show();
    }
    EditText field(String hint,String value){
        EditText v=new EditText(activity);ThemeUi.field(v);v.setHint(hint);v.setText(value);v.setSingleLine();return v;
    }
    void edit(Item old){
        if(repeat){PlanActivity.open(activity,"repeat",old==null?null:old.id());return;}
        if(old==null)return;
        LinearLayout form=box(true);form.setPadding(dp(20),dp(6),dp(20),dp(12));
        EditText title=field("取件码",old.title()),location=field("取件地址（可选）",old.detail());
        stack(form,title,6);stack(form,location,12);
        AlertDialog d=new ThemeUi.Builder(activity).setTitle("待取快递").setView(form)
            .setNegativeButton("取消",null).setPositiveButton("保存",null).show();
        d.getButton(-1).setOnClickListener(v->{
            String name=title.getText().toString().trim();
            if(name.isEmpty()){title.setError("请输入取件码");return;}
            save(new Item(old.id(),name,location.getText().toString().trim(),0,true,old.at(),old.origin()));d.dismiss();
        });
    }
}
