package com.wechattodo.assistant;

import android.app.*;
import android.content.*;
import android.graphics.Typeface;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Consumer;
import static com.wechattodo.assistant.BottomNavigation.Tab;
import static com.wechattodo.assistant.ThemeUi.*;

public final class PlanActivity extends Activity {
    private final VoiceInput voiceInput=new VoiceInput(this);
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results){
        super.onRequestPermissionsResult(code,permissions,results);
        voiceInput.permission(code,results);
    }

    static void open(Activity activity,String mode,String id){
        activity.startActivityForResult(new Intent(activity,PlanActivity.class)
                .putExtra("mode",mode).putExtra("id",id),710);
    }
    static final class State {
        String mode,id,name="";
        int kind,mask=31,month=1,day=1,annualDay=1,h=8,m;
        LocalDate start=LocalDate.now(),end;
        long seconds=1500,target;
        boolean loaded;
        EditorValues.Plan initial;
        EditorValues.Plan values(){
            return new EditorValues.Plan(name,seconds,target,h,m,kind,mask,month,
                    kind==3?annualDay:day,start,end,photos.snapshot());
        }
        final Photos photos=new Photos();
    }
    State s;
    LinearLayout root,page;
    BottomNavigation nav;
    private EditorLayout editorLayout;
    EditText name;
    private FormScroll form;
    final Handler handler=new Handler(Looper.getMainLooper());
    final List<Runnable> ticks=new ArrayList<>();

    boolean active, runningTimer;
    final BroadcastReceiver changed=new BroadcastReceiver(){public void onReceive(Context c,Intent i){
        if(s.mode.equals("timer"))render();else checkAlerts();
    }};
    int dp(int n){return ThemeUi.dp(this,n);}
    LinearLayout box(boolean row){
        LinearLayout v=new LinearLayout(this);v.setOrientation(row?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        v.setGravity(row?Gravity.CENTER_VERTICAL:Gravity.START);v.setClipChildren(false);v.setClipToPadding(false);return v;
    }
    TextView text(String str,int size,boolean bold){
        TextView t=new TextView(this);t.setText(str);t.setTextSize(size);t.setTextColor(INK);
        if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);return t;
    }
    TextView center(String str,int size,boolean bold){TextView t=text(str,size,bold);t.setGravity(Gravity.CENTER);return t;}
    TextView button(String str,boolean primary,Runnable r){
        TextView t=center(str,16,true);ThemeUi.button(t,primary);t.setOnClickListener(v->r.run());return t;
    }
    void add(LinearLayout p,View v,int gap){
        var lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(gap);p.addView(v,lp);
    }
    void flex(LinearLayout p,View v){p.addView(v,new LinearLayout.LayoutParams(0,-2,1));}
    LinearLayout card(){
        LinearLayout v=box(false);v.setBackground(new SoftSurface(v,21,false));v.setPadding(dp(17),dp(11),dp(17),dp(11));add(page,v,17);return v;
    }
    void row(LinearLayout p,String label,String value,Runnable r){
        LinearLayout v=box(true);v.setMinimumHeight(dp(48));flex(v,text(label,16,false));
        TextView t=text(value+"   ›",15,false);t.setTextColor(GREEN);v.addView(t);v.setOnClickListener(x->r.run());add(p,v,0);
    }
    void toast(String msg){Toast.makeText(this,msg,Toast.LENGTH_SHORT).show();}
    void route(String route){setResult(RESULT_OK,new Intent().putExtra("route",route));finish();}
    void create(Tab tab){
        leaveForm(()->{
            if(tab==Tab.TIMER){resetState();s.mode="newTimer";render();}
            else route("new:"+tab.name());
        });
    }
    private void leaveForm(Runnable next){
        capture();
        if(s.initial!=null && (s.photos.importing() || !s.initial.equals(s.values()))){
            EditorLayout.confirmDiscard(this,next);
        }else next.run();
    }
    private void resetState(){
        if(s!=null)s.photos.close(this);
        s=new State();
    }
    void load(Intent i){resetState();s.mode=i.getStringExtra("mode");s.id=i.getStringExtra("id");
    }
    private void fillVoice(VoiceDraft draft){capture();applyVoice(draft);render();}
    private void applyVoice(VoiceDraft d){
        if(!d.title.isBlank())s.name=d.title;
        if(s.mode.equals("repeat")){
            if(!s.loaded||d.hasFrequency){
                s.kind=d.kind;s.mask=d.mask;s.month=d.month;s.day=d.day;
                s.annualDay=Math.max(1,d.day);
            }
            if(d.hasStart)s.start=d.start;
            if(d.hasClock){s.h=d.hour;s.m=d.minute;}
            s.loaded=true;
        }else if(d.seconds>0||d.target>0||name==null){
            s.seconds=d.seconds;s.target=d.target;
        }
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==Photos.PICK||request==Photos.CAMERA){s.photos.result(this,request,result,data);return;}
        if(result!=RESULT_OK||data==null)return;
        if(request==710){setResult(result,data);finish();return;}

    }
    public Object onRetainNonConfigurationInstance(){capture();return s;}
    protected void onNewIntent(Intent i){super.onNewIntent(i);leaveForm(()->{load(i);render();});}
    protected void onCreate(Bundle b){
        super.onCreate(b);s=(State)getLastNonConfigurationInstance();
        if(s==null)load(getIntent());
        Reminders.channels(this);
        root=box(false);root.setBackgroundColor(SoftSurface.BG);
        getWindow().setDecorFitsSystemWindows(false);
        nav=new BottomNavigation(this,t->{
            if(t==Tab.TIMER && "newTimer".equals(s.mode) && Timers.list(this).isEmpty())return;
            leaveForm(()->{if(t==Tab.TIMER)timers(null);else route(t.name());});
        },()->create(Tab.TIMER));
        editorLayout=new EditorLayout(root,nav);
        nav.longAdd(()->nav.choose(this::create));
        setContentView(root);getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0,this::back);render();
    }
    void back(){
        leaveForm(()->{
            if((s.mode.equals("timer")&&s.id!=null)||(s.mode.equals("newTimer")&&!Timers.list(this).isEmpty()))timers(null);
            else finish();
        });
    }
    protected void onStart(){super.onStart();active=true;registerReceiver(changed,new IntentFilter(TaskStore.CHANGED),RECEIVER_NOT_EXPORTED);
        if(s.mode.equals("timer"))render();else{checkAlerts();tick();}}
    @Override protected void onPause(){voiceInput.cancel();super.onPause();}
    protected void onStop(){active=false;handler.removeCallbacksAndMessages(null);unregisterReceiver(changed);super.onStop();}
    void tick(){
        handler.removeCallbacksAndMessages(null);if(!active||ticks.isEmpty())return;
        for(Runnable r:ticks)r.run();
        if(runningTimer) {
            handler.postDelayed(this::tick,1000);
        } else if ("newTimer".equals(s.mode) && s.target==0) {
            // The preview shows minutes. Refresh when the displayed end minute changes.
            long end=System.currentTimeMillis()+s.seconds*1000L;
            handler.postDelayed(this::tick,60_000-Math.floorMod(end,60_000L));
        }
    }
    void capture(){if(name!=null)s.name=name.getText().toString();}

    void render(){
        var timers = "timer".equals(s.mode) ? Timers.list(this) : List.<Timers.Timer>of();
        if ("timer".equals(s.mode) && timers.isEmpty()) {
            resetState();
            s.mode = "newTimer";
        }
        name=null;runningTimer=false;ticks.clear();root.removeAllViews();
        boolean repeat=s.mode.equals("repeat"),edit=repeat||s.mode.equals("newTimer");
        PageHeader head=new PageHeader(this);head.setPadding(dp(20),dp(10),dp(20),dp(6));
        if(edit||s.id!=null)ThemeUi.addBack(head,"返回",this::back);
        TextView title=text(repeat?(s.id==null?"新建固定提醒":"编辑固定提醒"):"倒计时",23,true);
        if(!repeat)PageHeader.icon(title,R.drawable.nav_timer);head.title(title);root.addView(head,-1,-2);
        editorLayout.editing(edit);
        form=edit?new FormScroll():null;
        ScrollView scroll=edit?form:new ScrollView(this);scroll.setClipToPadding(false);
        // Keep scrolling fields inside the viewport when the keyboard lifts the footer.
        scroll.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->
            v.setClipBounds(new android.graphics.Rect(0,0,r-l,b-t)));
        page=box(false);page.setPadding(dp(20),dp(8),dp(20),dp(24));scroll.addView(page);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        nav.select(repeat?Tab.REPEAT:Tab.TIMER);nav.enabled(!edit);
        if(repeat)repeatForm();else if(edit)timerForm();else timerList(timers);
        if(edit){
            form.shortcut=s.photos.shortcut(head);
            if(s.initial==null)s.initial=s.values();
        }
        root.addView(nav,-1,nav.heightWithInset(0));
        tick();checkAlerts();
    }
    @Override protected void onDestroy(){
        if(isChangingConfigurations())s.photos.detach();else s.photos.close(this);
        super.onDestroy();
    }
    /** Reserve the selected time before spending any remaining height on thumbnails. */
    private final class FormScroll extends ScrollView {
        View strip, shortcut, wheels;
        TextView summary;
        LinearLayout frequency;
        View repeatLabel, choices, timerOptions, nextReminder;

        FormScroll() { super(PlanActivity.this); }

        @Override protected void onMeasure(int ws, int hs) {
            boolean full = true, compact = false, shortRepeat = false;
            if (editorLayout.typing() && MeasureSpec.getMode(hs) != MeasureSpec.UNSPECIFIED) {
                int width = MeasureSpec.getSize(ws) - page.getPaddingLeft() - page.getPaddingRight();
                int room = MeasureSpec.getSize(hs) - page.getPaddingTop()
                        - EditorLayout.rowHeight(name, width) - EditorLayout.rowHeight(wheels, width);
                compact = room < 0 && !wheels.hasFocus();
                int photos = EditorLayout.rowHeight(strip, width);
                if (frequency != null) {
                    // Fit the entire day/week/month/year selector before optional spacing.
                    int inner = width - frequency.getPaddingLeft() - frequency.getPaddingRight();
                    int gap = ((MarginLayoutParams) frequency.getLayoutParams()).topMargin;
                    int row = gap + EditorLayout.rowHeight(choices, inner);
                    full = room >= photos + row + dp(7);
                    shortRepeat = room - (full ? photos : 0)
                            < row + dp(17 + 11) + EditorLayout.rowHeight(repeatLabel, inner);
                } else {
                    full = room >= photos + EditorLayout.rowHeight(timerOptions, width);
                }
            }
            if (frequency != null) {
                repeatLabel.setVisibility(shortRepeat ? GONE : VISIBLE);
                frequency.setPadding(dp(17), shortRepeat ? 0 : dp(17), dp(17), dp(shortRepeat ? 7 : 11));
            }
            if (nextReminder != null && !editorLayout.typing() && s.photos.empty()
                    && MeasureSpec.getMode(hs) != MeasureSpec.UNSPECIFIED) {
                // An empty photo strip can move to the existing header shortcut.
                // Measure through the preview, independently of the previous layout.
                int width = MeasureSpec.getSize(ws) - page.getPaddingLeft() - page.getPaddingRight();
                int required = page.getPaddingTop() + dp(6);
                for (int i=0; i<page.getChildCount(); i++) {
                    View child=page.getChildAt(i);
                    if (child!=summary) required+=EditorLayout.rowHeight(child,width);
                    if (child==nextReminder) break;
                }
                full = required <= MeasureSpec.getSize(hs);
            }
            EditorLayout.showPhotos(strip, shortcut, full);
            if (compact) {
                String selected = "repeat".equals(s.mode)
                        ? String.format(Locale.ROOT, "提醒时间　%02d:%02d", s.h, s.m)
                        : "时长　" + duration(s.seconds * 1000L);
                String label = selected + "   ›";
                if (!label.contentEquals(summary.getText())) summary.setText(label);
            }
            wheels.setVisibility(compact ? GONE : VISIBLE);
            summary.setVisibility(compact ? VISIBLE : GONE);
            super.onMeasure(ws, hs);
        }
    }

    void input(String hint){
        name=new EditText(this);field(name);name.setSingleLine();name.setHint(hint);name.setText(s.name);add(page,name,4);
        form.strip=s.photos.strip(this,s.id==null?null:"r"+s.id,form::requestLayout);
        add(page,form.strip,4);
    }
    void date(LocalDate initial,LocalDate min,Consumer<LocalDate> pick){
        LocalDate d=initial.isBefore(min)?min:initial;
        DatePickerDialog dialog=new DatePickerDialog(this,(v,y,m,day)->pick.accept(LocalDate.of(y,m+1,day)),d.getYear(),d.getMonthValue()-1,d.getDayOfMonth());
        dialog.getDatePicker().setMinDate(min.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli());dialog.show();
    }
    NumberPicker wheel(int max,int value,String desc,Consumer<Integer> set){
        NumberPicker w=ThemeUi.timeWheel(this,max,value,desc,dp(max>100?24:29));
        w.setOnValueChangedListener((v,a,b)->set.accept(b));return w;
    }
    LinearLayout well(){
        LinearLayout v=box(true);v.setGravity(Gravity.CENTER);v.setBackground(SoftSurface.input(v,19));v.setPadding(dp(7),dp(6),dp(7),dp(6));add(page,v,14);
        form.wheels=v;
        form.summary=center("",17,true);
        form.summary.setTextColor(GREEN);
        form.summary.setMinHeight(dp(48));
        form.summary.setVisibility(View.GONE);
        form.summary.setOnClickListener(button->{
            getWindow().getInsetsController().hide(WindowInsets.Type.ime());
            form.scrollTo(0,0);
        });
        add(page,form.summary,4);
        return v;
    }
    String stamp(long at){return Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy年M月d日 HH:mm"));}
    String day(LocalDate d){return d.equals(LocalDate.now())?"今天":d.format(DateTimeFormatter.ofPattern("yyyy年M月d日"));}
    RepeatRule rule(){return new RepeatRule(s.kind,s.mask,s.month,s.kind==3?s.annualDay:s.day,s.start,s.end);}
    long next(){return rule().next(System.currentTimeMillis(),ZoneId.systemDefault(),LocalTime.of(s.h,s.m));}
    void repeatForm(){
        Utilities.Item old=Utilities.list(this,true).stream().filter(i->i.id().equals(s.id)).findFirst().orElse(null);
        if(!s.loaded){
            if(old!=null){
                RepeatRule r=old.rule();s.name=old.title();s.kind=r.kind();s.mask=r.mask();s.month=r.month();s.day=r.day();s.annualDay=Math.max(1,r.day());
                s.start=r.start().getYear()==1970?LocalDate.now():r.start();s.end=r.end();
                LocalTime time=LocalTime.parse(old.detail());s.h=time.getHour();s.m=time.getMinute();
            }else{s.month=s.start.getMonthValue();s.day=s.annualDay=s.start.getDayOfMonth();}
            s.loaded=true;
        }
        input("输入提醒事项");
        TextView preview=center("",14,false);Runnable refresh=()->{long n=next();preview.setText(n==0?"所选范围内没有提醒时间":"下次提醒　"+stamp(n));};
        LinearLayout clock=well();clock.addView(wheel(23,s.h,"时",v->{s.h=v;refresh.run();}),dp(100),dp(145));
        clock.addView(center(":",31,true));clock.addView(wheel(59,s.m,"分",v->{s.m=v;refresh.run();}),dp(100),dp(145));
        LinearLayout freq=form.frequency=card();
        form.repeatLabel=text("重复",16,true);
        freq.addView(form.repeatLabel,-1,-2);
        LinearLayout seg=box(true);
        form.choices=seg;
        seg.setBackground(SoftSurface.input(seg,16));seg.setPadding(dp(5),dp(1),dp(5),dp(1));add(freq,seg,7);
        for(int i=0;i<4;i++){int k=i;TextView t=center(new String[]{"每日","每周","每月","每年"}[i],15,k==s.kind);
            ThemeUi.buttonSize(t,15);t.setMinHeight(dp(48));if(k==s.kind)selectedSegment(t);
            t.setOnClickListener(v->{capture();s.kind=k;render();});flex(seg,t);}
        if(s.kind==1){
            LinearLayout days=box(true);add(freq,days,8);
            for(int i=0;i<7;i++){int bit=1<<i;TextView t=center("一二三四五六日".substring(i,i+1),16,false);
                if(i>0)days.addView(new Space(this),dp(5),1);
                ThemeUi.buttonSize(t,15);t.setMinHeight(dp(48));if((s.mask&bit)!=0)selectedSegment(t);
                t.setOnClickListener(v->{capture();s.mask^=bit;render();});flex(days,t);}
        }
        if(s.kind==2)row(freq,"每月日期",s.day==0?"最后一天":s.day+" 日",this::monthDay);
        if(s.kind==3)row(freq,"每年日期",s.month+" 月 "+s.annualDay+" 日",this::annual);
        LinearLayout dates=card();
        row(dates,"开始日期",day(s.start),()->date(s.start,LocalDate.now(),d->{capture();s.start=d;render();}));
        row(dates,"结束日期",s.end==null?"长期有效":day(s.end),()->new ThemeUi.Builder(this).setTitle("结束日期")
            .setItems(new String[]{"长期有效","指定日期"},(d,i)->{capture();if(i==0){s.end=null;render();}
            else date(s.end==null?s.start:s.end,s.start.isAfter(LocalDate.now())?s.start:LocalDate.now(),v->{s.end=v;render();});}).show());
        form.nextReminder=preview;
        refresh.run();add(page,preview,16);
        if(old!=null){TextView remove=button("删除固定提醒",false,()->new ThemeUi.Builder(this).setTitle("删除固定提醒？").setNegativeButton("取消",null)
            .setPositiveButton("删除",(d,i)->{Utilities.remove(this,old);saved();}).show());remove.setTextColor(RED);add(page,remove,16);}
        TextView done=button("完成",true,()->{
            capture();if(s.name.isBlank()){name.setError("请输入提醒事项");return;}
            long at=next();if(at==0){toast("请检查重复日期和起止日期");return;}
            boolean enabled=old==null||old.enabled();
            String id=old==null?"r"+UUID.randomUUID():old.id();
            if(!s.photos.ready(this)||!s.photos.save(this,"r"+id))return;
            Utilities.put(this,new Utilities.Item(id,s.name.strip(),LocalTime.of(s.h,s.m).toString(),
                s.kind==1?s.mask:127,enabled,enabled?at:0,rule().encode()));
            if(enabled)Reminders.warnIfUnavailable(this,Reminders.CHANNEL);
            saved();
        });
        voiceInput.addActions(root,s.id==null?"REPEAT":null,done,20,10,this::fillVoice);
    }
    void saved(){Reminders.scheduleNext(this);TaskStore.signalChange(this);route("REPEAT");}
    void selected(TextView t){
        t.setSelected(true);var bg=new android.graphics.drawable.GradientDrawable();bg.setCornerRadius(dp(14));bg.setColor(OLIVE);t.setBackground(bg);t.setTextColor(0xff303923);
    }
    private void selectedSegment(TextView label){
        selected(label);
        label.setBackground(new android.graphics.drawable.InsetDrawable(label.getBackground(),0,dp(4),0,dp(4)));
        label.setPadding(0,0,0,0);
    }
    void monthDay(){
        GridLayout grid=new GridLayout(this);grid.setColumnCount(7);int[] choice={s.day};
        for(int i=1;i<=32;i++){
            int n=i%32;TextView v=center(n==0?"每月最后一天":""+n,15,false);
            var lp=new GridLayout.LayoutParams();lp.columnSpec=GridLayout.spec(GridLayout.UNDEFINED,n==0?7:1,1f);lp.width=0;lp.height=dp(48);
            if(n==s.day)selected(v);grid.addView(v,lp);
            v.setOnClickListener(x->{choice[0]=n;for(int j=0;j<grid.getChildCount();j++){TextView q=(TextView)grid.getChildAt(j);q.setSelected(false);q.setBackground(null);q.setTextColor(INK);}selected(v);});
        }
        LinearLayout panel=box(false);panel.setPadding(dp(14),0,dp(14),0);add(panel,grid,0);add(panel,center("当月没有所选日期时，在月末提醒",13,false),8);
        new ThemeUi.Builder(this).setTitle("每月日期").setView(panel).setNegativeButton("取消",null)
            .setPositiveButton("确定",(d,i)->{capture();s.day=choice[0];render();}).show();
    }
    private void dateValues(NumberPicker wheel, int count, String unit) {
        // The selected row can bypass NumberPicker.Formatter on some devices.
        String[] labels = new String[count];
        for (int i=0; i<count; i++) labels[i]=(i+1)+" "+unit;
        wheel.setDisplayedValues(null);
        wheel.setMaxValue(count);
        wheel.setDisplayedValues(labels);
    }

    private NumberPicker dateWheel(int max, int value, String unit) {
        NumberPicker wheel = new NumberPicker(this);
        wheel.setMinValue(1);
        dateValues(wheel,max,unit);
        wheel.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        wheel.setValue(value);
        ThemeUi.styleWheel(wheel,unit,dp(25));
        return wheel;
    }
    void annual(){
        LinearLayout panel=box(false);
        panel.setPadding(dp(16),dp(8),dp(16),dp(4));
        LinearLayout p=box(true);
        p.setGravity(Gravity.CENTER);
        p.setBackground(SoftSurface.input(p,17));
        panel.addView(p,-1,-2);
        NumberPicker month=dateWheel(12,s.month,"月");
        NumberPicker day=dateWheel(Month.of(s.month).length(true),s.annualDay,"日");
        month.setOnValueChangedListener((v,a,b)->{
            int count=Month.of(b).length(true);
            if(day.getMaxValue()!=count)dateValues(day,count,"日");
        });
        for (NumberPicker w : new NumberPicker[]{month,day}) {
            p.addView(w,new LinearLayout.LayoutParams(0,dp(156),1));
        }
        new ThemeUi.Builder(this).setTitle("每年日期").setView(panel).setNegativeButton("取消",null)
            .setPositiveButton("确定",(d,i)->{capture();s.month=month.getValue();s.annualDay=day.getValue();render();}).show();
    }
    void timers(String id){resetState();s.mode="timer";s.id=id;render();}
    String clock(long ms){
        long sec=(ms+999)/1000,h=sec/3600%24;
        return String.format(Locale.ROOT,h==0&&sec<86400?"%2$02d:%3$02d":"%1$02d:%2$02d:%3$02d",h,sec/60%60,sec%60);
    }
    String duration(long ms){long days=ms/86400000;return (days==0?"":days+" 天 ")+clock(ms);}
    /** Give each shortcut its own tap area. Narrow screens wrap instead of overlapping. */
    private final class MinuteKeys extends ViewGroup {
        private int columns, gap, rowHeight, contentWidth;

        MinuteKeys(){
            super(PlanActivity.this);
            setClipChildren(false);
        }

        @Override protected void onMeasure(int ws,int hs){
            int width=MeasureSpec.getSize(ws);
            int min=dp(48);
            rowHeight=dp(48);
            for(int i=0;i<getChildCount();i++){
                TextView button=(TextView)getChildAt(i);
                min=Math.max(min,(int)Math.ceil(button.getPaint().measureText(button.getText().toString()))+dp(12));
                rowHeight=Math.max(rowHeight,button.getLineHeight()+dp(8));
            }
            contentWidth=width;
            columns=width>=6*min+5*dp(4)?6:width>=3*min+2*dp(4)?3:2;
            gap=Math.min(dp(8),Math.max(0,(width-columns*min)/(columns-1)));
            int childHeight=MeasureSpec.makeMeasureSpec(rowHeight,MeasureSpec.EXACTLY);
            for(int i=0;i<getChildCount();i++){
                int col=i%columns;
                getChildAt(i).measure(MeasureSpec.makeMeasureSpec(edge(col+1)-edge(col)-gap,MeasureSpec.EXACTLY),childHeight);
            }
            int rows=(getChildCount()+columns-1)/columns;
            setMeasuredDimension(width,resolveSize(rowHeight*rows+dp(6)*(rows-1),hs));
        }
        private int edge(int col){return (contentWidth+gap)*col/columns;}
        @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
            for(int i=0;i<getChildCount();i++){
                View child=getChildAt(i);
                int x=edge(i%columns),y=(i/columns)*(rowHeight+dp(6));
                child.layout(x,y,x+child.getMeasuredWidth(),y+rowHeight);
            }
        }
    }

    void timerForm(){
        input("计时名称（选填）");
        if(s.target>0)s.seconds=Math.max(0,(s.target-System.currentTimeMillis()+999)/1000);
        LinearLayout wheels=well();
        TextView end=text("",15,false);end.setTextColor(GREEN);end.setGravity(Gravity.CENTER);end.setMinHeight(dp(48));
        int[] presets={1,5,10,15,25,30};
        TextView[] shortcuts=new TextView[presets.length];
        Runnable preview = new Runnable() {
            long lastMinute = Long.MIN_VALUE;
            public void run() {
                long at = s.target > 0 ? s.target : System.currentTimeMillis() + s.seconds * 1000;
                long minute = at / 60000;
                if (minute == lastMinute) return;
                lastMinute = minute;
                end.setText(getString(R.string.timer_end_preview,stamp(at)));
            }
        };
        ticks.add(preview);
        Runnable update=()->{
            preview.run();
            for(int i=0;i<presets.length;i++){
                TextView key=shortcuts[i];
                boolean on=s.target==0&&s.seconds==60L*presets[i];
                if(key.getBackground()!=null&&key.isSelected()==on)continue;
                key.setSelected(on);
                ThemeUi.button(key,on,12,48);
                key.setBackground(new android.graphics.drawable.InsetDrawable(key.getBackground(),0,dp(2),0,dp(3)));
                key.setPadding(0,0,0,0);
            }
        };
        long[] scales={86400,3600,60,1};int[] limits={9999,23,59,59};
        for(int j=0;j<4;j++){
            int i=j;String label="天时分秒".substring(i,i+1);
            LinearLayout col=box(false);add(col,center(label,14,false),0);
            NumberPicker w=wheel(limits[i],(int)(s.seconds/scales[i]%(limits[i]+1)),label,v->{
                long previous=s.seconds/scales[i]%(limits[i]+1);s.seconds+=(v-previous)*scales[i];s.target=0;update.run();tick();
            });
            col.addView(w,-1,dp(144));flex(wheels,col);
        }
        LinearLayout options=box(false);
        form.timerOptions=options;
        add(page,options,0);
        add(options,end,3);
        end.setOnClickListener(v->{capture();chooseTarget(s.target>0?s.target:System.currentTimeMillis()+s.seconds*1000,t->{s.target=t;render();});});
        add(options,text("快捷时间 · 分钟",15,true),16);
        MinuteKeys quick=new MinuteKeys();add(options,quick,10);
        for(int i=0;i<presets.length;i++){
            int m=presets[i];
            TextView b=shortcuts[i]=center(""+m,16,true);
            b.setOnClickListener(v->{capture();s.target=0;s.seconds=m*60L;render();});quick.addView(b);
        }
        update.run();
        TextView start=button("开始计时",true,()->{
            root.clearFocus();capture();long left=s.target>0?s.target-System.currentTimeMillis():s.seconds*1000;
            if(left<=0){toast("请选择未来的结束时间或输入计时时长");return;}
            Timers.Timer t=Timers.start(this,UUID.randomUUID().toString(),s.name.isBlank()?"倒计时":s.name.strip(),left,left,s.target>0);
            if(!s.photos.ready(this)||!s.photos.save(this,"c"+t.id()))return;
            Reminders.warnIfUnavailable(this,Reminders.CHANNEL);
            Timers.put(this,t);CloudSync.changed(this);Timers.remember(this,t);Timers.schedule(this,t);timers(t.id());
        });
        voiceInput.addActions(root,"TIMER",start,20,10,this::fillVoice);
        SharedPreferences recent=getSharedPreferences("recentTimers",0);LinearLayout entries=null;
        for(int i=0;i<3;i++)try{
            String raw=recent.getString(""+i,null);if(raw==null)continue;
            var a=new org.json.JSONArray(raw);String label=a.getString(0);long ms=a.getLong(1);
            if(entries==null){add(page,text("最近使用",16,true),24);entries=card();}
            row(entries,label,duration(ms),()->leaveForm(()->{
                resetState();s.mode="newTimer";s.name=label;s.seconds=(ms+999)/1000;render();
            }));
        }catch(org.json.JSONException ignored){}
    }
    void chooseTarget(long at,Consumer<Long> callback){
        var now=ZonedDateTime.now();var initial=Instant.ofEpochMilli(at).atZone(now.getZone());
        new DeadlinePickerDialog(this,initial.isBefore(now)?now.plusMinutes(1):initial,now.toLocalDate())
            .show(t->{if(t<=System.currentTimeMillis()||t-System.currentTimeMillis()>=864000000000L)toast("请选择未来 9999 天内的时间");else callback.accept(t);},"结束时间");
    }
    void toggle(Timers.Timer t){
        if(t.ringing()||t.left(this)==0)return;
        if(t.fixed()){
            chooseTarget(t.wall(),at->{long left=at-System.currentTimeMillis();Timers.Timer n=Timers.start(this,t.id(),t.name(),left,left,true);Timers.put(this,n);CloudSync.changed(this);Timers.schedule(this,n);render();});return;
        }
        Timers.Timer n=t.pause(this);Timers.put(this,n);CloudSync.changed(this);Timers.schedule(this,n);render();
    }
    void timerList(List<Timers.Timer> list){
        runningTimer=list.stream().anyMatch(t->!t.ringing() && t.paused()==0);
        // Only re-read persistent state when a visible timer reaches zero.
        ticks.add(() -> {
            for (Timers.Timer timer : list) {
                if (!timer.ringing() && timer.paused() == 0 && timer.left(this) == 0) {
                    checkAlerts();
                    break;
                }
            }
        });
        Timers.Timer focus=Timers.get(this,s.id);
        if(focus!=null){
            boolean target=focus.fixed()&&!focus.ringing();
            if(!target){
                add(page,center(focus.name(),21,true),12);
                add(page,center(focus.ringing()?"已结束":focus.paused()>0?"已暂停":"计时中",14,false),4);
            }
            TimerDial dial=new TimerDial(this);FrameLayout holder=new FrameLayout(this);holder.setClipChildren(false);
            int width=Math.min(dp(284),getResources().getDisplayMetrics().widthPixels-dp(60));
            holder.addView(dial,new FrameLayout.LayoutParams(width,width,Gravity.CENTER));
            LinearLayout face=box(false);face.setGravity(Gravity.CENTER);
            String caption=target?(focus.name().equals("倒计时")?"剩余时间":"距离"+focus.name()+"还有"):"共 "+duration(focus.total());
            TextView top=center(caption,15,false),digits=center("",50,true),bottom=center("",23,false);
            top.setSingleLine();top.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            top.setTextColor(0xff68756e);bottom.setTextColor(0xff68756e);
            ThemeUi.buttonSize(top,15);ThemeUi.buttonSize(bottom,23);
            digits.setSingleLine();digits.setIncludeFontPadding(false);
            digits.setAutoSizeTextTypeUniformWithConfiguration(18,62,1,android.util.TypedValue.COMPLEX_UNIT_DIP);
            add(face,top,0);face.addView(digits,-1,dp(76));add(face,bottom,0);
            holder.addView(face,new FrameLayout.LayoutParams((int)(width*.64),-2,Gravity.CENTER));add(page,holder,target?10:25);
            if(target)add(page,center("目标时间",13,false),24);
            TextView goal=center(target?stamp(focus.wall()):"",target?20:16,true);
            if(target)ThemeUi.buttonSize(goal,20);
            if(!target)goal.setText(getString(R.string.timer_end_label,stamp(focus.wall())));
            if(target||(!focus.ringing()&&focus.paused()==0))add(page,goal,target?5:20);
            ticks.add(()->{long left=focus.left(this);long days=left/86400000;dial.progress(left/(float)focus.total());
                String number=days>0?days+" 天":clock(left);
                if(!number.contentEquals(digits.getText())){
                    android.text.SpannableString value=new android.text.SpannableString(number);
                    if(days>0)value.setSpan(new android.text.style.RelativeSizeSpan(.36f),number.length()-2,number.length(),0);
                    digits.setText(value);
                }
                bottom.setVisibility(days>0?View.VISIBLE:View.GONE);
                if(days>0)bottom.setText(String.format(Locale.ROOT,"%02d:%02d:%02d",left/3600000%24,left/60000%60,left/1000%60));
            });
            if(!PhotoStore.ids(this,"c"+focus.id()).isEmpty())add(page,new Photos().strip(this,"c"+focus.id(),null),8);
            LinearLayout actions=box(true);add(page,actions,22);
            flex(actions,button(focus.ringing()?"停止":"取消计时",false,()->{Timers.finish(this,focus.id(),false);timers(null);}));
            actions.addView(new Space(this),dp(15),1);
            TextView primary=button(focus.ringing()?"再来一次":focus.fixed()?"调整日期":focus.paused()>0?"继续":"暂停",true,()->{
                if(focus.ringing()){timers(Timers.finish(this,focus.id(),true));}else toggle(focus);
            });
            if(!focus.ringing())ThemeUi.buttonIcon(primary,focus.fixed()?R.drawable.ic_nav_daily:
                    focus.paused()>0?R.drawable.timer_play:R.drawable.timer_pause);
            flex(actions,primary);
        }
        int section=-1;
        LinearLayout other=null;
        for(Timers.Timer t:list){
            if(t.equals(focus))continue;
            if(focus!=null){
                if(other==null){
                    add(page,text("其他计时",15,true),34);
                    other=card();
                }

                LinearLayout line=box(true);
                line.setMinimumHeight(dp(48));
                TextView title=text(t.name()+PhotoStore.badge(this,"c"+t.id()),15,false);
                title.setSingleLine();title.setEllipsize(android.text.TextUtils.TruncateAt.END);
                title.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.home_clock,0,0,0);
                title.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(INK));
                title.setCompoundDrawablePadding(dp(9));
                flex(line,title);
                TextView value=text("",15,false);value.setTextColor(GREEN);line.addView(value);
                line.setOnClickListener(v->timers(t.id()));add(other,line,0);
                ticks.add(()->value.setText(getString(R.string.timer_row_duration,t.paused()>0?"已暂停  ":"",duration(t.left(this)))));
                continue;
            }
            int group=t.paused()>0?1:0;
            if(group!=section){section=group;add(page,text(group==0?"计时":"已暂停",16,true),18);}
            LinearLayout card=card();card.setOnClickListener(v->timers(t.id()));
            LinearLayout line=box(true);flex(line,text(t.name()+PhotoStore.badge(this,"c"+t.id()),18,true));
            TextView control=button(t.ringing()?"停止":t.fixed()?"调整日期":t.paused()>0?"继续":"暂停",false,()->{
                if(t.ringing())Timers.finish(this,t.id(),false);else toggle(t);
            });
            if(!t.ringing())ThemeUi.buttonIcon(control,t.fixed()?R.drawable.ic_nav_daily:t.paused()>0?R.drawable.timer_play:R.drawable.timer_pause);
            line.addView(control);add(card,line,0);
            TextView time=text("",30,true);add(card,time,5);
            TextView hint=text("",14,false);add(card,hint,4);
            ProgressBar bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);bar.setMax(1000);
            bar.setProgressTintList(android.content.res.ColorStateList.valueOf(OLIVE));add(card,bar,8);
            ticks.add(()->{long left=t.left(this);time.setText(duration(left));bar.setProgress((int)(1000d*left/t.total()));
                hint.setText(t.ringing()?"已结束":t.paused()>0?"已暂停":"预计 "+stamp(System.currentTimeMillis()+left)+" 结束");});
        }
        if(other!=null){
            TextView all=center("查看全部计时",15,true);all.setTextColor(GREEN);all.setMinHeight(dp(48));
            all.setOnClickListener(v->timers(null));add(page,all,8);
        }
    }
    void checkAlerts(){if(active)Timers.alert(this);}
}
