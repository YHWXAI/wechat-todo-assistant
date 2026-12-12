package com.wechattodo.assistant;

import android.app.*;
import android.content.*;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.StateListDrawable;
import android.graphics.drawable.ColorDrawable;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Consumer;
import static com.wechattodo.assistant.ThemeUi.*;
import static com.wechattodo.assistant.BottomNavigation.Tab;
import static com.wechattodo.assistant.NoteStore.Note;

public final class NotesActivity extends Activity {
    private final VoiceInput voiceInput=new VoiceInput(this);
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results){
        super.onRequestPermissionsResult(code,permissions,results);
        voiceInput.permission(code,results);
    }

    static final int M=-1,W=-2,MUTED=0xff606e66;
    Map<String,String> categories;
    static final class Draft {
        String title="",body="",source="",category;
        long id,time;
        boolean task,pinned;
        EditorValues.Text initial;
        String originalBody,initialText,sharedSubject;
        final Photos photos=new Photos();
        Long due;
    }
    static final class State {
        Draft draft;
        boolean choosing;
        String filter="全部",query="";
    }
    BottomNavigation nav;
    private EditorLayout editorLayout;
    State state;
    NoteStore store;
    NoteLock lock;
    private final java.util.concurrent.ExecutorService storage =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private int openGeneration;
    private boolean stopped, opening;
    private List<Note> loadedNotes = List.of();
    private SwipeCardLayout openNoteCard;
    private boolean loadFailed;
    private boolean saveNote(Note note) {
        try {
            store.save(note);
            return true;
        } catch (RuntimeException error) {
            Toast.makeText(this,"笔记未保存，请稍后重试",Toast.LENGTH_LONG).show();
            return false;
        }
    }
    private void reloadNotes() {
        try {
            loadedNotes = store.list();
            loadFailed = false;
        } catch (RuntimeException error) {
            loadedNotes = List.of();
            loadFailed = true;
        }
        rows();
    }
    LinearLayout page,items;
    boolean granted,waiting;
    AlertDialog modal;
    PopupWindow menu;

    // Keep potentially long text out of the activity transaction and saved-instance bundle.
    static final Map<String,Draft> incoming=new HashMap<>();
    static void open(Activity a,String body,String subject,String source,long time,TaskStore.Task task){
        Draft d=new Draft();d.body=body;d.source=source;d.time=time;d.sharedSubject=subject;
        d.title=task==null?new ImportText(body,subject).title():Objects.toString(task.title(),"");
        if(task!=null){d.originalBody=body;d.initialText=d.body=TaskText.editable(d.title,body);d.id=task.id();d.task=true;d.due=task.due();d.category=task.category()==TaskCategory.WORK?"工作":"日常";}
        String key=UUID.randomUUID().toString();incoming.put(key,d);
        a.startActivityForResult(new Intent(a,NotesActivity.class).putExtra("draft",key),710);
    }
    int dp(int n){return ThemeUi.dp(this,n);}
    LinearLayout box(boolean row){
        LinearLayout l=new LinearLayout(this);l.setOrientation(row?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);l.setGravity(row?Gravity.CENTER_VERTICAL:Gravity.START);
        l.setClipChildren(false);l.setClipToPadding(false);return l;
    }
    TextView text(String s,int size,boolean bold){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(INK);if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);return t;
    }
    TextView action(String s,Runnable run){
        TextView t=text(s,15,true);t.setTextColor(GREEN);t.setGravity(17);t.setMinHeight(dp(48));t.setMinWidth(dp(48));t.setPadding(dp(8),0,dp(8),0);
        t.setOnClickListener(v->run.run());return t;
    }
    void grow(LinearLayout parent,View v){
        parent.addView(v,parent.getOrientation()==LinearLayout.HORIZONTAL?new LinearLayout.LayoutParams(0,W,1):new LinearLayout.LayoutParams(M,0,1));
    }
    void gap(LinearLayout parent,View v,int top){
        var lp=new LinearLayout.LayoutParams(M,W);lp.topMargin=dp(top);parent.addView(v,lp);
    }
    void soft(View v,int radius){v.setBackground(new SoftSurface(v,radius,false));}
    EditText field(String hint,String value,int size,boolean single,Consumer<String> changed){
        EditText e=new EditText(this);e.setSingleLine(single);e.setBackground(null);e.setTextColor(INK);e.setHintTextColor(0xff78847b);
        e.setTextSize(size);e.setHint(hint);e.setText(value);e.setPadding(0,dp(8),0,dp(8));e.setSaveEnabled(false);
        e.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){changed.accept(s.toString());}
            public void afterTextChanged(Editable s){}
        });return e;
    }
    public Object onRetainNonConfigurationInstance(){return state;}
    protected void onCreate(Bundle b){
        super.onCreate(b);
        store=new NoteStore(this);lock=new NoteLock(this);
        state=(State)getLastNonConfigurationInstance();
        if(state==null){
            state=new State();String key=getIntent().getStringExtra("draft");
            state.draft=incoming.remove(key);
            if(key!=null&&state.draft==null){Toast.makeText(this,"请重新分享文字",Toast.LENGTH_SHORT).show();finish();return;}
            state.choosing=state.draft!=null&&!state.draft.task;
            String create=getIntent().getStringExtra("create");
            if(create!=null){
                Draft d=state.draft=new Draft();d.task=!create.equals("NOTES");
                if(d.task){
                    d.source=TaskStore.MANUAL_SOURCE;d.category=create.equals("WORK")?"工作":"日常";
                    String day=getIntent().getStringExtra("day");
                    if(day!=null)d.due=LocalDate.parse(day).atTime(18,0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
                }
            }
        }
        LinearLayout root=box(false);root.setBackgroundColor(SoftSurface.BG);
        getWindow().setDecorFitsSystemWindows(false);
        page=box(false);page.setPadding(dp(20),dp(12),dp(20),dp(6));grow(root,page);
        nav=new BottomNavigation(this,t->{

            if(t==Tab.NOTES){if(state.draft!=null)discard(()->{state.draft=null;enter();});return;}
            discard(()->route(t.name()));
        },()->{if(granted&&state.draft==null){state.draft=newNote();editor();}});
        editorLayout=new EditorLayout(root,nav);
        nav.longAdd(()->nav.choose(t->discard(()->{
            if(t==Tab.NOTES){state.draft=newNote();enter();}
            else route("new:"+t.name());
        })));
        nav.enabled(false);
        nav.select(Tab.NOTES);root.addView(nav,M,nav.heightWithInset(0));setContentView(root);
        getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0,this::back);
        if(state.choosing)choose();else enter();
        if (opening) waitForInitialContent(root);
    }

    private void waitForInitialContent(View root) {
        long deadline = android.os.SystemClock.uptimeMillis() + 100;
        root.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                // Keep the preceding window visible while the local store initializes.
                if (opening && android.os.SystemClock.uptimeMillis() < deadline) return false;
                root.getViewTreeObserver().removeOnPreDrawListener(this);
                return true;
            }
        });
    }
    void route(String s){setResult(RESULT_OK,new Intent().putExtra("route",s));finish();}
    private EditorValues.Text values(Draft d){
        return new EditorValues.Text(d.title,d.body,category(d),d.pinned,d.due,d.photos.snapshot());
    }
    void discard(Runnable next){
        Draft draft=state.draft;
        if(draft==null||draft.initial==null){next.run();return;}
        Runnable leave=()->{draft.photos.close(this);next.run();};
        if(draft.photos.importing()||!draft.initial.equals(values(draft))){
            modal=EditorLayout.confirmDiscard(this,leave);
        }else leave.run();
    }
    void back(){
        if(!granted||state.draft==null||state.draft.task){discard(this::finish);return;}
        discard(()->{state.draft=null;list();});
    }
    void enter(){
        if(state.draft!=null&&state.draft.task){editor();return;}
        if(waiting)return;
        waiting=true;
        Runnable ok=()->{
            if(isFinishing()||isDestroyed())return;
            if (stopped) { waiting = false; return; }
            opening = true;
            int generation = ++openGeneration;
            storage.execute(() -> {
                boolean opened;
                try { store.getWritableDatabase(); opened = true; }
                catch (RuntimeException error) { opened = false; }
                boolean ready = opened;
                runOnUiThread(() -> {
                    if (generation != openGeneration || isFinishing() || isDestroyed()) return;
                    waiting = opening = false;
                    if (!ready) {
                        Toast.makeText(this,"无法打开本机笔记，请稍后重试。请勿清除数据。",Toast.LENGTH_LONG).show();
                        finish();
                        return;
                    }
                    granted = true;
                    if(lock.enabled())getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
                    else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
                    if(state.draft==null){list();page.post(this::readClip);}else editor();
                });
            });
        };
        if(lock.enabled()&&!granted)lock.unlock(ok);else lock.first(ok);
    }
    protected void onStop(){
        stopped = true;
        if(opening){openGeneration++;waiting=opening=false;}
        if(granted&&lock.enabled()&&!isChangingConfigurations()){
            if(state.draft!=null)state.draft.photos.detach();
            loadedNotes=List.of();items=null;granted=false;if(menu!=null)menu.dismiss();if(modal!=null)modal.dismiss();
            page.removeAllViews();
        }
        super.onStop();
    }
    protected void onRestart(){super.onRestart();stopped=false;if(!granted&&!state.choosing&&!waiting)enter();}
    protected void onDestroy(){if(state!=null&&state.draft!=null){if(isChangingConfigurations())state.draft.photos.detach();else state.draft.photos.close(this);}if(lock.cancel!=null)lock.cancel.cancel();storage.execute(store::close);storage.shutdown();super.onDestroy();}
    void choose(){
        Draft d=state.draft;
        LinearLayout l=box(false);l.setPadding(dp(24),dp(12),dp(24),dp(16));
        TextView title=text("保存到刺猬待办",19,true);title.setGravity(17);l.addView(title,M,dp(48));
        TextView preview=text(TaskText.editable(d.sharedSubject,d.body),15,false);preview.setMaxLines(6);preview.setEllipsize(TextUtils.TruncateAt.END);
        ThemeUi.field(preview);gap(l,preview,10);
        for(boolean task:new boolean[]{false,true}){
            TextView t=action(task?"添加为待办":"保存为笔记",()->{
                modal.dismiss();state.choosing=false;d.task=task;
                if(task){
                    d.title="";
                    String s=d.body.strip();if(s.length()>2000)s=s.substring(0,2000);
                    TaskRules.Match match=TaskRules.notificationTask(s);
                    if(match!=null)d.due=TaskRules.clipboardDeadline(s,match,Instant.ofEpochMilli(d.time).atZone(ZoneId.systemDefault()),System.currentTimeMillis());
                }
                enter();
            });button(t,!task);buttonIcon(t,task?R.drawable.action_check:R.drawable.nav_notes);gap(l,t,14);
        }
        gap(l,action("取消",this::finish),6);
        modal=new Builder(this).setView(l).setOnCancelListener(x->finish()).show();
    }
    void line(LinearLayout l){View v=new View(this);v.setBackgroundColor(0xffd7dfd9);l.addView(v,M,Math.max(1,dp(1)));}
    String category(Draft d){
        if(d.category!=null)return d.category;
        String text=d.title+"\n"+d.body;
        String kind=ImportText.category(text,d.task);
        if(d.task)return kind.equals("工作")||TaskCategory.classify(text,TaskStore.MANUAL_SOURCE)==TaskCategory.WORK?"工作":"日常";
        for(var entry:categories.entrySet())if(entry.getValue().isEmpty()&&text.contains(entry.getKey()))return entry.getKey();
        for(var entry:categories.entrySet())if(kind.equals(entry.getValue()))return entry.getKey();
        return "未分类";
    }
    String date(long t,String pattern){return DateTimeFormatter.ofPattern(pattern).format(Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()));}
    private void applyVoice(Draft d,VoiceDraft voice){
        boolean empty=d.body.isBlank();
        if(!d.task&&empty&&d.title.isBlank())d.title=voice.title;
        d.body=empty?voice.body:d.body+"\n"+voice.body;
        if(d.task&&voice.due!=null)d.due=voice.due;
    }

    private View reminderTimeRow(Draft draft){
        LinearLayout row=box(true);
        GradientDrawable surface=new GradientDrawable();
        surface.setCornerRadius(dp(16));
        surface.setColor(0xffe1e9d1);
        row.setBackground(surface);
        row.setClipToOutline(true);
        TextView time=action("",()->{});
        time.setTextSize(17);
        time.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        time.setMinHeight(dp(54));
        time.setPadding(dp(18),dp(6),dp(15),dp(6));
        time.setCompoundDrawablePadding(dp(12));
        var clock=getDrawable(R.drawable.home_clock).mutate();
        clock.setTint(GREEN);
        var arrow=getDrawable(R.drawable.home_chevron).mutate();
        arrow.setTint(GREEN);
        time.setCompoundDrawablesRelativeWithIntrinsicBounds(clock,null,arrow,null);
        TextView clear=action("×",()->{});
        clear.setTextSize(24);
        clear.setContentDescription("清除提醒时间");
        for(TextView button:new TextView[]{time,clear}){
            button.setBackground(new android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(0x2256612c),null,null));
        }
        Runnable show=()->{
            boolean set=draft.due!=null;
            String value=getString(R.string.select_reminder_time);
            if(set){
                ZonedDateTime at=Instant.ofEpochMilli(draft.due).atZone(ZoneId.systemDefault());
                LocalDate today=LocalDate.now();
                String day=at.toLocalDate().equals(today)?"今天":at.toLocalDate().equals(today.plusDays(1))?"明天":
                        date(draft.due,at.getYear()==today.getYear()?"M月d日":"yyyy年M月d日");
                value=day+"  "+date(draft.due,"HH:mm")+" 提醒";
            }
            time.setText(value);
            clear.setVisibility(set?View.VISIBLE:View.GONE);
        };
        time.setOnClickListener(v->{
            ZonedDateTime now=ZonedDateTime.now();
            ZonedDateTime initial=draft.due==null||draft.due<System.currentTimeMillis()
                    ?now.plusHours(1):Instant.ofEpochMilli(draft.due).atZone(now.getZone());
            new DeadlinePickerDialog(this,initial,now.toLocalDate()).show(t->{
                draft.due=t;show.run();
            },getString(R.string.select_reminder_time));
        });
        clear.setOnClickListener(v->{draft.due=null;show.run();});
        row.addView(time,new LinearLayout.LayoutParams(0,W,1));
        row.addView(clear,dp(50),dp(52));
        show.run();
        return row;
    }

    private TextView toolbarAction(String label,Runnable click){
        TextView button=action(label,click);
        button.setMaxLines(1);
        button.setAutoSizeTextTypeUniformWithConfiguration(dp(12),Math.max(dp(12)+1,Math.round(button.getTextSize())),1,
                android.util.TypedValue.COMPLEX_UNIT_PX);
        return button;
    }

    void editor(){
        Draft d=state.draft;categories=d.task?Map.of():store.categories();page.removeAllViews();
        editorLayout.editing(true);
        nav.enabled(false);PageHeader header=new PageHeader(this);addBack(header,"返回",this::back);
        TextView heading=text("",21,true);header.title(heading);page.addView(header,M,dp(50));
        View photos=d.photos.strip(this,(d.task?"t":"n")+d.id,()->{});
        if(d.initial==null)d.initial=values(d);
        String storage = !d.task && CloudSync.notesEnabled(this) ? "同步至云端" : "保存在本机";
        TextView source=text(d.source.isEmpty()?storage:d.source,12,false);source.setGravity(Gravity.END);source.setTextColor(MUTED);
        TextView pick=action("",()->{});GradientDrawable bg=new GradientDrawable();bg.setColor(0xffe1e9d1);bg.setCornerRadius(dp(12));pick.setBackground(new InsetDrawable(bg,0,dp(2),0,dp(2)));
        pick.setMaxLines(1);pick.setEllipsize(TextUtils.TruncateAt.END);
        pick.setPadding(dp(10),0,dp(10),0);
        pick.setMinimumHeight(dp(48));
        pick.setCompoundDrawablesRelativeWithIntrinsicBounds(0,0,R.drawable.ic_sort_dropdown,0);
        pick.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(GREEN));
        pick.setCompoundDrawablePadding(dp(5));
        Runnable update=()->{
            String category=category(d);
            if(!category.contentEquals(pick.getText())){
                pick.setText(category);
                pick.setContentDescription(getString(R.string.note_category_label,category));
                pick.setTooltipText(category);
            }
            String kind=d.task?(TaskStore.MANUAL_SOURCE.equals(d.source)?category:"")+"待办":"笔记";
            String label=(d.id==0?"新建":"编辑")+kind;
            if(!label.contentEquals(heading.getText()))heading.setText(label);
        };
        update.run();
        EditText body=field(d.task?"要做什么？":"记下想保存的内容…",d.body,d.task?18:16,false,s->{d.body=s;update.run();});
        body.setGravity(Gravity.TOP|Gravity.START);body.setLineSpacing(dp(4),1);body.setVerticalScrollBarEnabled(true);
        View photoAction=d.photos.shortcut(header);
        LinearLayout card = new LinearLayout(this) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int width = MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight();
                int room = MeasureSpec.getSize(heightSpec);
                for (int i = 0; i < getChildCount(); i++) {
                    View row = getChildAt(i);
                    if (row != body && row != photos) room -= EditorLayout.rowHeight(row, width);
                }
                int vertical = dp(d.task ? 16 : 20);
                int lines = editorLayout.typing() ? (d.task ? 4 : 5) : 1;
                room -= body.getPaddingTop() + body.getPaddingBottom() + lines * body.getLineHeight();
                boolean bounded = MeasureSpec.getMode(heightSpec) != MeasureSpec.UNSPECIFIED;
                boolean full = !bounded || room >= vertical + EditorLayout.rowHeight(photos, width);
                EditorLayout.showPhotos(photos, photoAction, full);
                // Only trim decorative padding after folding the strip. Never shrink the actions.
                int trim = bounded ? Math.min(vertical - dp(8), Math.max(0, vertical - room)) : 0;
                int top = dp(d.task ? 10 : 12) - trim / 2;
                setPadding(dp(18), top, dp(18), vertical - trim - top);
                super.onMeasure(widthSpec, heightSpec);
            }
        };
        card.setOrientation(LinearLayout.VERTICAL);
        card.setClipChildren(false);
        card.setClipToPadding(false);
        soft(card,22);card.setPadding(dp(18),dp(12),dp(18),dp(8));
        var lp=new LinearLayout.LayoutParams(M,0,1);lp.setMargins(0,dp(16),0,dp(d.task?16:20));page.addView(card,lp);
        if(d.task){
            LinearLayout meta=box(true);
            meta.addView(pick);
            source.setSingleLine(true);
            source.setEllipsize(TextUtils.TruncateAt.END);
            source.setPadding(dp(10),0,0,0);
            grow(meta,source);
            card.addView(meta,M,W);
        }else card.addView(source,M,W);
        if(!d.task){
            EditText title=field("标题（选填）",d.title,21,true,s->{d.title=s;update.run();});
            title.setTypeface(Typeface.DEFAULT_BOLD);card.addView(title,M,dp(54));line(card);
        }
        card.addView(body,new LinearLayout.LayoutParams(M,0,1));
        card.addView(photos,M,W);
        LinearLayout foot=new LinearLayout(this){
            @Override protected void onMeasure(int ws,int hs){
                // Keep the actions in one row. Only the category name may be abbreviated.
                int width=MeasureSpec.getSize(ws);
                int used=0;
                for(int i=0;i<getChildCount();i++){
                    if(getChildAt(i) instanceof TextView action && action!=pick){
                        int limit=Math.max(dp(48),width/3);
                        if(action.getMaxWidth()!=limit)action.setMaxWidth(limit);
                        action.measure(MeasureSpec.makeMeasureSpec(limit,MeasureSpec.AT_MOST),hs);
                        used+=action.getMeasuredWidth();
                    }
                }
                int available=Math.max(dp(48),width-used-dp(4));
                if(pick.getMaxWidth()!=available)pick.setMaxWidth(available);
                super.onMeasure(ws,hs);
            }
        };
        foot.setGravity(Gravity.CENTER_VERTICAL);
        if(!d.task&&d.source.isEmpty()){
            TextView pin=toolbarAction(d.pinned?"取消置顶":"置顶",()->{});
            pin.setOnClickListener(v->{d.pinned=!d.pinned;pin.setText(d.pinned?"取消置顶":"置顶");});foot.addView(pin);
        }
        grow(foot,new View(this));
        if(!d.task&&d.id!=0)foot.addView(toolbarAction("复制正文",()->copy(new Note(0,d.title,d.body,category(d),false,0))));
        if(!d.task)foot.addView(pick);
        pick.setOnClickListener(v->{
            LinearLayout choices=box(false);choices.setPadding(dp(5),dp(5),dp(5),dp(5));
            GradientDrawable surface=new GradientDrawable();surface.setColor(0xfff8faf7);surface.setCornerRadius(dp(18));
            int screen=getWindow().getDecorView().getWidth();
            int maxWidth=screen-dp(32),width=dp(128);
            menu=new PopupWindow(choices,width,W,true);menu.setBackgroundDrawable(surface);
            menu.setElevation(dp(8));menu.setOutsideTouchable(true);
            String[] choicesList=d.task?new String[]{"日常","工作"}:categories.keySet().toArray(new String[0]);
            for(String c:choicesList){
                boolean selected=c.equals(category(d));
                TextView option=action(c,()->{d.category=c;update.run();menu.dismiss();});
                option.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);option.setPadding(dp(13),dp(6),dp(10),dp(6));
                option.setSelected(selected);
                if(selected)option.setCompoundDrawablesRelativeWithIntrinsicBounds(0,0,R.drawable.action_check,0);
                width=Math.max(width,(int)Math.ceil(option.getPaint().measureText(c))+dp(62));
                if(selected)option.setBackground(bg.getConstantState().newDrawable());
                else option.setTextColor(INK);
                choices.addView(option,M,W);
            }
            width=Math.min(maxWidth,width);
            menu.setWidth(width);
            if(d.task){
                menu.showAsDropDown(pick,0,dp(4));
                return;
            }
            int[] pos=new int[2];pick.getLocationInWindow(pos);
            choices.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
            int height=Math.min(choices.getMeasuredHeight(),Math.max(dp(96),pos[1]-dp(40)));
            ScrollView scroll=new ScrollView(this);scroll.setVerticalScrollBarEnabled(false);scroll.addView(choices);menu.setContentView(scroll);menu.setHeight(height);
            int x=pick.getLayoutDirection()==View.LAYOUT_DIRECTION_RTL?pos[0]:pos[0]+pick.getWidth()-width;
            menu.showAtLocation(pick,Gravity.TOP|Gravity.LEFT,Math.max(dp(16),Math.min(x,screen-width-dp(16))),
                    Math.max(dp(8),pos[1]-height-dp(6)));
        });
        if(!d.task){line(card);card.addView(foot,M,dp(56));}
        TextView save=action("完成",()->{
            if(!d.photos.ready(this))return;
            if(d.body.isBlank()&&(d.task||d.title.isBlank())&&d.photos.empty()){body.setError("请输入内容或添加图片");return;}
            // Keep each SQLite row readable in a CursorWindow, including the original task on edits.
            if(d.body.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>800000||(!d.task&&d.title.length()>512)){
                Toast.makeText(this,d.task?"内容过长，请分段保存":"标题或正文过长，请缩短标题或分段保存。原文未截断。",Toast.LENGTH_LONG).show();return;
            }
            if(d.task){
                if(d.due!=null&&d.due<=System.currentTimeMillis()&&d.id==0){Toast.makeText(this,"请选择未来的提醒时间或清除时间",Toast.LENGTH_SHORT).show();return;}
                boolean work=category(d).equals("工作");
                // Changing only time, category or photos must preserve legacy text verbatim.
                boolean unchanged=d.body.equals(d.initialText);
                String savedBody=unchanged?d.originalBody:d.body;
                String name=unchanged&&!d.title.isBlank()?d.title:TaskText.title(savedBody);
                if(name.equals("查看链接")&&d.sharedSubject!=null&&!d.sharedSubject.isBlank())
                    name=new ImportText(savedBody,d.sharedSubject).title();
                try{d.id=TaskStore.get(this).importTask(d.id,d.source,name,savedBody,d.due,work?TaskCategory.WORK:TaskCategory.DAILY);}
                catch(RuntimeException error){Toast.makeText(this,"待办未保存，请检查记录或存储空间",Toast.LENGTH_LONG).show();return;}
                if(!d.photos.save(this,"t"+d.id))return;
                if(d.due!=null)Reminders.warnIfUnavailable(this,Reminders.CHANNEL);
                Reminders.scheduleNext(this);TaskStore.signalChange(this);route(work?"WORK":"DAILY");
            }else{
                String name=d.title.isBlank()?(d.body.isBlank()?"图片笔记":new ImportText(d.body,null).title()):d.title.strip();
                String savedCategory=category(d);
                try{d.id=store.save(new Note(d.id,name,d.body,savedCategory,d.pinned,0));}
                catch(RuntimeException error){Toast.makeText(this,"笔记未保存，请稍后重试",Toast.LENGTH_LONG).show();return;}
                if(!d.photos.save(this,"n"+d.id))return;
                CloudSync.noteChanged(this);
                d.photos.close(this);
                getSystemService(android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(page.getWindowToken(),0);
                state.draft=null;
                if (!"全部".equals(state.filter)) state.filter=savedCategory;
                if (!matches(name,d.body,state.query.strip().toLowerCase(Locale.ROOT))) state.query="";
                list();
            }
        });button(save,true);
        if(d.task){
            var reminderLayout=new LinearLayout.LayoutParams(M,W);
            reminderLayout.bottomMargin=dp(12);
            page.addView(reminderTimeRow(d),reminderLayout);
        }
        voiceInput.addActions(page,d.id==0?(d.task?"TASK":"NOTES"):null,save,0,0,draft->{
            if(state.draft!=d)return;
            applyVoice(d,draft);
            editor();
        });
    }
    void manage(){
        LinearLayout l=box(false);l.setPadding(dp(20),0,dp(20),dp(10));
        ArrayList<String> names=new ArrayList<>(store.categories().keySet());names.remove("未分类");
        for(String name:names){
            LinearLayout row=box(true);
            grow(row,action(name,()->rename(name)));
            TextView handle=action("☰",()->{Collections.rotate(names.subList(0,names.indexOf(name)+1),1);store.reorder(names);manage();});
            handle.setContentDescription("拖动排序，点击置顶"+name);
            handle.setOnLongClickListener(v->v.startDragAndDrop(ClipData.newPlainText("分类",name),new View.DragShadowBuilder(v),name,0));
            row.setOnDragListener((v,e)->{
                if(e.getAction()==DragEvent.ACTION_DROP&&names.contains(e.getLocalState())){
                    int index=names.indexOf(name);names.remove(e.getLocalState());names.add(index,(String)e.getLocalState());store.reorder(names);manage();
                }
                return true;
            });
            row.addView(handle);l.addView(row);
        }
        l.addView(action("＋ 新增分类",()->rename(null)));
        ScrollView sc=new ScrollView(this);sc.addView(l);
        if(modal!=null)modal.dismiss();
        modal=new Builder(this).setTitle("管理分类").setView(sc).setPositiveButton("完成",null).setOnDismissListener(x->{state.filter="全部";if(granted&&state.draft==null&&!isDestroyed())list();}).show();
    }
    void rename(String old){
        modal.dismiss();EditText e=new EditText(this);e.setSingleLine();e.setText(old);e.setHint("分类名称");e.setMinimumHeight(dp(48));
        Builder b=new Builder(this);b.setTitle(old==null?"新增分类":"编辑分类");b.setView(ThemeUi.dialogField(e)).setNegativeButton("取消",null).setPositiveButton("完成",null);
        if(old!=null)b.setNeutralButton("删除",(x,i)->{
            modal=new Builder(this).setTitle("删除分类？").setMessage("其中的笔记将移至未分类。").setNegativeButton("取消",null)
                .setPositiveButton("删除",(y,j)->{store.change(old,null);manage();}).show();
        });
        modal=b.show();modal.getButton(-1).setOnClickListener(v->{
            String name=e.getText().toString().strip();
            if(name.isEmpty()||name.length()>16||name.equals("全部")||(!name.equals(old)&&store.categories().containsKey(name))){
                e.setError("请输入不重复的分类名，最多 16 个字符");return;
            }
            store.change(old,name);manage();
        });
    }
    boolean checkClip;
    final BroadcastReceiver alarms=new BroadcastReceiver(){public void onReceive(Context c,Intent i){Timers.alert(NotesActivity.this);}};
    protected void onPause(){voiceInput.cancel();unregisterReceiver(alarms);super.onPause();}
    protected void onResume(){super.onResume();registerReceiver(alarms,new IntentFilter(TaskStore.CHANGED),RECEIVER_NOT_EXPORTED);Timers.alert(this);checkClip=true;readClip();}
    public void onWindowFocusChanged(boolean focus){super.onWindowFocusChanged(focus);if(focus)readClip();}
    void readClip(){
        if(state==null||!checkClip||!hasWindowFocus()||!granted||state.draft!=null||isFinishing())return;
        checkClip=false;MainActivity.importClipboard(this);
    }
    protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==Photos.PICK||request==Photos.CAMERA){
            if(state.draft!=null){state.draft.photos.result(this,request,result,data);}
            return;
        }
        if(request==710&&result==RESULT_OK){setResult(result,data);finish();}
        else if(granted&&state.draft==null)list();
    }
    private Draft newNote() {
        Draft draft = new Draft();
        if (!"全部".equals(state.filter)) draft.category = state.filter;
        return draft;
    }

    private View searchBar() {
        FrameLayout bar = new FrameLayout(this);
        TextView clear = action("×", () -> {});
        clear.setTextSize(23);
        clear.setTextColor(MUTED);
        clear.setContentDescription("清空搜索");
        clear.setVisibility(state.query.isEmpty() ? View.GONE : View.VISIBLE);
        EditText search = field("搜索笔记", state.query, 15, true, value -> {
            state.query = value;
            clear.setVisibility(value.isEmpty() ? View.GONE : View.VISIBLE);
            rows();
            if (items!=null) ((ScrollView)items.getParent()).scrollTo(0, 0);
        });
        ThemeUi.field(search);
        search.setMinHeight(dp(48));
        search.setPaddingRelative(dp(14),dp(14),dp(48),dp(14));
        search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        search.setOnEditorActionListener((v,id,event) -> {
            if (id != android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) return false;
            getSystemService(android.view.inputmethod.InputMethodManager.class)
                    .hideSoftInputFromWindow(v.getWindowToken(),0);
            return true;
        });
        clear.setOnClickListener(v -> search.getText().clear());
        bar.addView(search, M, W);
        bar.addView(clear, new FrameLayout.LayoutParams(dp(48),dp(48),Gravity.END | Gravity.CENTER_VERTICAL));
        return bar;
    }

    void list(){
        page.removeAllViews();
        editorLayout.editing(false);
        nav.enabled(true);
        PageHeader head=new PageHeader(this);
        TextView label=text("笔记",23,true);PageHeader.icon(label,R.drawable.nav_notes);head.title(label);
        head.addView(action("隐私",()->lock.settings(this::enter)));page.addView(head,M,dp(50));
        gap(page,searchBar(),12);
        categoryBar();
        ScrollView sc=new ScrollView(this);sc.setClipToPadding(false);
        sc.setOnScrollChangeListener((view, x, y, oldX, oldY) -> closeNoteSwipe());
        sc.setFillViewport(true);
        items=box(false);items.setPadding(0,dp(6),0,dp(20));sc.addView(items);grow(page,sc);reloadNotes();
    }
    private void categoryBar() {
        LinearLayout bar = box(true);
        HorizontalScrollView strip = new HorizontalScrollView(this);
        strip.setHorizontalScrollBarEnabled(false);
        strip.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        // Leave room for the raised face on every edge, including the first and last tabs.
        int shadow = dp(14);
        LinearLayout filters = box(true);
        filters.setPadding(shadow, 0, shadow, 0);
        strip.addView(filters);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, W, 1);
        lp.leftMargin = -shadow;
        bar.addView(strip, lp);
        ArrayList<String> names = new ArrayList<>(store.categories().keySet());
        names.add(0, "全部");
        for (String name : names) {
            TextView tab = text(name, 15, true);
            tab.setSingleLine();
            tab.setGravity(Gravity.CENTER);
            tab.setMinWidth(dp(48));
            tab.setMinHeight(dp(66));
            StateListDrawable states = new StateListDrawable();
            states.addState(new int[]{android.R.attr.state_pressed}, new SoftSurface(tab, 12, true));
            states.addState(new int[]{android.R.attr.state_selected}, new SoftSurface(tab, 12, false));
            states.addState(new int[]{android.R.attr.state_focused}, new SoftSurface(tab, 12, true));
            states.addState(new int[0], new ColorDrawable(0));
            tab.setBackground(new InsetDrawable(states, dp(1), dp(15), dp(1), dp(15)));
            tab.setPadding(dp(13), dp(17), dp(13), dp(17));
            tab.setFocusable(true);
            tab.setOnClickListener(v -> {
                if (!name.equals(state.filter)) {
                    state.filter = name;
                    selectCategory(filters);
                    rows();
                    ((ScrollView)items.getParent()).scrollTo(0, 0);
                }
                revealCategory(strip, v);
            });
            filters.addView(tab);
        }
        selectCategory(filters);
        strip.post(() -> revealCategory(strip, filters.getChildAt(Math.max(0, names.indexOf(state.filter)))));
        bar.addView(action("分类", this::manage));
        gap(page, bar, 1);
    }

    private void revealCategory(HorizontalScrollView strip, View tab) {
        View row = strip.getChildAt(0);
        int left = tab.getLeft() - strip.getScrollX() - row.getPaddingLeft();
        int width = strip.getWidth() - row.getPaddingLeft() - row.getPaddingRight();
        if (left < 0) strip.scrollBy(left, 0);
        else if (left + tab.getWidth() > width) strip.scrollBy(left + tab.getWidth() - width, 0);
    }

    private void selectCategory(LinearLayout filters) {
        for (int i = 0; i < filters.getChildCount(); i++) {
            TextView tab = (TextView) filters.getChildAt(i);
            boolean selected = state.filter.contentEquals(tab.getText());
            tab.setSelected(selected);
            tab.setTextColor(selected ? GREEN : INK);
        }
    }

    void copy(Note n){
        ClipData clip=ClipData.newPlainText(getPackageName(),n.body());
        PersistableBundle extras=new PersistableBundle();extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE,true);
        clip.getDescription().setExtras(extras);getSystemService(android.content.ClipboardManager.class).setPrimaryClip(clip);
    }
    private static boolean matches(String title, String body, String query) {
        return query.isEmpty() || (title+"\n"+body).toLowerCase(Locale.ROOT).contains(query);
    }
    void rows(){
        if(items==null)return;
        openNoteCard = null;
        items.removeAllViews();
        items.setGravity(Gravity.TOP);
        if (loadFailed) {
            items.setGravity(Gravity.CENTER_VERTICAL);
            gap(items, emptyMessage(this,"笔记读取失败"),0);
            gap(items, action("重新加载",this::reloadNotes),4);
            return;
        }
        String group="";
        String query=state.query.strip().toLowerCase(Locale.ROOT);
        for(Note n:loadedNotes){
            if(!state.filter.equals("全部")&&!state.filter.equals(n.category()))continue;
            if(!matches(n.title(),n.body(),query))continue;
            String section=n.pinned()?"置顶":"最近编辑";
            if(!group.equals(section)){group=section;gap(items,text(section,14,true),12);}
            LinearLayout card=box(true);
            card.setBackground(SoftSurface.raisedFace());
            String preview=n.preview();
            boolean compact=preview.isEmpty();
            card.setGravity(compact ? Gravity.CENTER_VERTICAL : Gravity.BOTTOM);
            card.setPadding(dp(14),dp(compact?6:2),dp(14),dp(compact?6:12));
            TextView name=text(n.title()+PhotoStore.badge(this,"n"+n.id()),16,true);
            name.setSingleLine();
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setGravity(Gravity.CENTER_VERTICAL);
            TextView copy=action("⧉",()->copy(n));
            copy.setTextSize(22);
            copy.setContentDescription("复制正文");
            copy.setBackground(new InsetDrawable(new SoftSurface(copy,12,false),dp(2),dp(4),dp(2),dp(4)));
            copy.setPadding(0,0,0,0);
            copy.setIncludeFontPadding(false);
            var cp=new LinearLayout.LayoutParams(dp(48),dp(48));
            cp.gravity=Gravity.END|Gravity.CENTER_VERTICAL;
            TextView date=text("  "+date(n.created(),"M月d日"),12,false);
            date.setSingleLine();
            date.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
            date.setTextColor(MUTED);
            if (compact) {
                grow(card,name);
                card.addView(date);
                cp.leftMargin=dp(10);
                card.addView(copy,cp);
            } else {
                LinearLayout left=box(false),right=box(false);
                grow(card,left);
                card.addView(right);
                right.setMinimumWidth(dp(76));
                TextView desc=text(preview,14,false);
                desc.setSingleLine();
                desc.setEllipsize(TextUtils.TruncateAt.END);
                desc.setGravity(Gravity.CENTER_VERTICAL);
                desc.setTextColor(MUTED);
                int captionHeight=Math.max(dp(21),desc.getLineHeight()+dp(2));
                left.addView(name,M,Math.max(dp(40),name.getLineHeight()+dp(2)));
                left.addView(desc,M,captionHeight);
                cp.bottomMargin=-dp(4);
                right.addView(copy,cp);
                date.setMinWidth(dp(76));
                right.addView(date,M,captionHeight);
            }
            SwipeCardLayout swipe = new SwipeCardLayout(this);
            swipe.setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View view, android.graphics.Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(18));
                }
            });
            swipe.setClipToOutline(true);
            swipe.setSwipeContent(card, () -> {
                if (openNoteCard != swipe) closeNoteSwipe();
                openNoteCard = swipe;
            });
            swipe.addSwipeAction(n.pinned() ? "取消置顶" : "置顶", () -> togglePin(n),
                    SwipeCardLayout.ACTION_BLUE, true);
            swipe.addSwipeAction("移动", () -> moveNote(n), SwipeCardLayout.ACTION_AMBER, true);
            swipe.addSwipeAction("删除", () -> confirmDelete(n), SwipeCardLayout.ACTION_RED, true);
            card.setOnClickListener(v -> {
                if (swipe.closeSwipe()) return;
                closeNoteSwipe();
                Draft draft = new Draft();
                draft.id = n.id();
                draft.title = n.title();
                draft.body = n.body();
                draft.category = n.category();
                draft.pinned = n.pinned();
                state.draft = draft;
                editor();
            });
            card.setOnLongClickListener(v -> {
                swipe.showSwipeActions();
                return true;
            });
            FrameLayout surface = new FrameLayout(this);
            soft(surface, 18);
            surface.addView(swipe, new FrameLayout.LayoutParams(M, W));
            gap(items, surface, 12);
        }
        if (items.getChildCount()==0) {
            items.setGravity(Gravity.CENTER_VERTICAL);
            String message = !query.isEmpty() ? "未找到相关笔记"
                    : "全部".equals(state.filter) ? "暂无笔记" : "当前分类暂无笔记";
            gap(items,emptyMessage(this,message),0);
        }
    }
    private void closeNoteSwipe() {
        if (openNoteCard != null) {
            openNoteCard.closeSwipe();
            openNoteCard = null;
        }
    }

    private void togglePin(Note note) {
        if (saveNote(new Note(note.id(), note.title(), note.body(), note.category(),
                !note.pinned(), note.created()))) reloadNotes();
    }

    private void moveNote(Note note) {
        String[] names = store.categories().keySet().toArray(new String[0]);
        modal = new Builder(this).setTitle("移动至").setItems(names, (dialog, position) -> {
            if (saveNote(new Note(note.id(), note.title(), note.body(), names[position],
                    note.pinned(), note.created()))) reloadNotes();
        }).show();
    }

    private void confirmDelete(Note note) {
        modal = new Builder(this).setTitle("删除这条笔记？").setNegativeButton("取消", null)
                .setPositiveButton("删除", (dialog, button) -> {
                    store.delete(note.id());
                    PhotoStore.clear(this, "n" + note.id());
                    reloadNotes();
                }).show();
    }
}
