package com.wechattodo.assistant;

import android.app.*;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Consumer;

final class Dashboard {
    private static final int INK=SoftSurface.INK, MUTED=ThemeUi.MUTED_TEXT, RED=ThemeUi.RED;
    private final Activity a;
    private final ZoneId zone;
    private final LocalDate today;
    Runnable warningAction;
    private final Runnable refresh;
    private final Consumer<LocalDate> calendar;
    private final Runnable overdue;
    Dashboard(Activity a,ZonedDateTime renderedAt,Runnable refresh,Consumer<LocalDate> calendar,Runnable overdue) {
        zone=renderedAt.getZone(); today=renderedAt.toLocalDate();
        this.a=a; this.refresh=refresh; this.calendar=calendar; this.overdue=overdue;
    }
    private int dp(int n){return Math.round(n*a.getResources().getDisplayMetrics().density);}
    private LinearLayout row(boolean vertical){
        LinearLayout v=new LinearLayout(a);
        v.setOrientation(vertical?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setClipChildren(false);
        v.setClipToPadding(false);
        return v;
    }
    private void pad(View v,int h,int y){v.setPadding(dp(h),dp(y),dp(h),dp(y));}
    private void stack(LinearLayout parent,View v,int margin){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.topMargin=dp(margin);
        parent.addView(v,lp);
    }
    private void flex(LinearLayout parent,View v){
        parent.addView(v,new LinearLayout.LayoutParams(0,-2,1));
    }
    private TextView text(String s,int size,int color,boolean bold){
        TextView t=new TextView(a);
        t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setIncludeFontPadding(false);
        if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }
    private ImageView icon(int res){
        ImageView i=new ImageView(a);
        i.setImageResource(res);
        return i;
    }
    private void space(LinearLayout v,int w){v.addView(new Space(a),dp(w),1);}
    private void raised(View v,int r){v.setBackground(new SoftSurface(v,r,false));}
    private LocalDate date(long time){return Instant.ofEpochMilli(time).atZone(zone).toLocalDate();}
    private void chooseDate(){
        new DatePickerDialog(a,(picker,y,m,d)->calendar.accept(LocalDate.of(y,m+1,d)),
                today.getYear(),today.getMonthValue()-1,today.getDayOfMonth()).show();
    }

    private TextView notesNumber;
    void showNoteCount(int count) {
        notesNumber.setText(count < 0 ? "—" : Integer.toString(count));
    }

    View build(List<TaskStore.Task> tasks,long now,int noteCount,Runnable list,Runnable notes,Runnable parcel,Runnable repeat,
               Consumer<TaskStore.Task> open,Consumer<TaskStore.Task> complete){
        LinearLayout page=row(true);
        page.setGravity(Gravity.TOP);
        List<View> previews=new ArrayList<>();
        PageHeader head=new PageHeader(a);
        head.addView(icon(R.mipmap.ic_launcher),dp(30),dp(30));
        LinearLayout dateTitle=row(false);
        TextView dateLabel=text(today.format(DateTimeFormatter.ofPattern("M月d日",Locale.CHINA)),16,INK,false);
        dateLabel.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        dateTitle.addView(dateLabel);
        space(dateTitle,10);
        dateTitle.addView(text(today.format(DateTimeFormatter.ofPattern("EEEE",Locale.CHINA)),15,MUTED,false));
        head.title(dateTitle);
        ImageView cal=icon(R.drawable.ic_nav_daily);
        cal.setColorFilter(INK);
        cal.setPadding(dp(16),dp(10),dp(4),dp(10));
        cal.setContentDescription("按日期查看待办");
        cal.setOnClickListener(v->chooseDate());
        head.addView(cal,dp(48),dp(48));
        stack(page,head,18);
        String warning=Reminders.issue(a).message();
        if(!warning.isEmpty()){
            TextView notice=text(warning+"　›",14,RED,false);pad(notice,14,12);
            notice.setMinHeight(dp(48));
            notice.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            GradientDrawable bg=new GradientDrawable();bg.setColor(0xfff6e7de);bg.setCornerRadius(dp(14));notice.setBackground(bg);
            notice.setOnClickListener(v->warningAction.run());stack(page,notice,14);
        }

        List<TaskStore.Task> pending=new ArrayList<>(),late=new ArrayList<>();
        int done=0,lateToday=0,openCount=0;
        for(TaskStore.Task task:tasks){
            boolean dueToday=task.due()!=null && today.equals(date(task.due()));
            if(TaskGroups.overdue(task.done(),task.due(),now)){
                late.add(task);
                if(dueToday)lateToday++;
                continue;
            }
            if(!task.done())openCount++;
            if(dueToday){
                if(task.done())done++;else pending.add(task);
            }
        }
        pending.sort(Comparator.comparing(TaskStore.Task::due));
        LinearLayout card=row(false);
        card.setBaselineAligned(false);
        card.setPadding(dp(6),dp(8),dp(16),dp(8));
        raised(card,26);
        card.setOnClickListener(v->calendar.accept(today));

        // Use the entire pending count even when only the next few rows fit.
        int total=done+pending.size()+lateToday;
        int screenWidth=a.getResources().getConfiguration().screenWidthDp;
        int dialSize=Math.max(60,Math.min(80,Math.round(screenWidth*.187f)));
        LinearLayout summary=row(true);
        summary.setGravity(Gravity.CENTER);
        summary.addView(progress(pending.size(),done,total,dialSize),dp(dialSize),dp(dialSize));
        TextView heading=text("今日待办",16,INK,true);
        heading.setGravity(Gravity.CENTER);
        heading.setMaxLines(1);
        heading.setAutoSizeTextTypeUniformWithConfiguration(12,16,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        stack(summary,heading,10);
        card.addView(summary,dp(dialSize+24),-2);

        LinearLayout rows=row(true);
        flex(card,rows);
        if(pending.isEmpty()){
            TextView empty=text(lateToday>0?"今日剩余事项请在「已超时待办」查看":done>0?"今天的待办已全部完成":"今天暂无待办",15,MUTED,false);
            empty.setGravity(Gravity.CENTER);
            stack(rows,empty,0);
        }
        for(int i=0;i<Math.min(3,pending.size());i++){
            TaskStore.Task task=pending.get(i);
            if(i>0){
                View divider=new View(a);
                divider.setBackgroundColor(0x18000000);
                LinearLayout.LayoutParams line=new LinearLayout.LayoutParams(-1,1);
                line.leftMargin=dp(14);
                rows.addView(divider,line);
                previews.add(divider);
            }
            LinearLayout item=row(false);
            item.setBaselineAligned(false);
            View check=new View(a);
            check.setBackground(new android.graphics.drawable.InsetDrawable(new SoftSurface(check,10,true),dp(14)));
            check.setContentDescription("完成 "+task.display());
            check.setOnClickListener(v->complete.accept(task));
            item.addView(check,dp(48),dp(48));
            TextView body=text(task.display(),15,INK,true);
            body.setMaxLines(2);
            body.setEllipsize(TextUtils.TruncateAt.END);
            flex(item,body);
            space(item,6);
            item.addView(text(TaskGroups.clock(task.due(),zone),14,INK,true));
            item.setOnClickListener(v->open.accept(task));
            stack(rows,item,0);
            previews.add(item);
        }
        TextView more=text("查看全部 "+pending.size()+" 项  ›",13,MUTED,false);
        more.setGravity(Gravity.CENTER);
        stack(rows,more,2);
        stack(page,card,23);
        LinearLayout pair=row(false);
        flex(pair,category(R.drawable.home_tasks,a.getString(R.string.tasks),openCount,"项待完成",list));
        space(pair,18);
        flex(pair,category(R.drawable.home_notes,a.getString(R.string.notes),noteCount,"条笔记",notes));
        stack(page,pair,22);
        LinearLayout tools=row(false);
        flex(tools,category(R.drawable.home_parcel,"快递待取",Utilities.count(a,false),"件待取",parcel));
        space(tools,18);
        flex(tools,category(R.drawable.home_repeat,"固定提醒",Utilities.count(a,true),"项已开启",repeat));
        stack(page,tools,20);
        LinearLayout bar=row(false);raised(bar,21);pad(bar,15,10);
        TextView lateCount=text(String.valueOf(late.size()),32,late.isEmpty()?MUTED:RED,true);
        lateCount.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP,32);
        bar.addView(lateCount);
        space(bar,10);
        flex(bar,text("已超时待办",16,INK,true));
        bar.setMinimumHeight(dp(66));
        bar.setOnClickListener(v->overdue.run());
        if(!late.isEmpty()){
            TextView clear=action("一键清理",RED);
            ThemeUi.buttonSize(clear,13);pad(clear,12,9);
            clear.setCompoundDrawablesWithIntrinsicBounds(R.drawable.home_trash,0,0,0);
            clear.setCompoundDrawablePadding(dp(3));
            clear.setOnClickListener(v->confirm(late));
            bar.addView(clear);
        }
        stack(page,bar,21);
        return new HomeViewport(page,bar,previews,pending.size(),more);
    }
    private record Tile(View box,View body,View number,View art){}
    private final List<Tile> tiles=new ArrayList<>();

    // The parent has already reserved system insets and the bottom navigation.
    // Measure real text (including permission warnings) before allocating preview rows.
    private final class HomeViewport extends FrameLayout {
        final LinearLayout page,bar;
        final List<View> previews;
        final int total;
        final TextView more;
        int lastW=-1,lastH=-1;
        HomeViewport(LinearLayout page,LinearLayout bar,List<View> previews,int total,TextView more){
            super(a);
            this.page=page;this.bar=bar;this.previews=previews;this.total=total;this.more=more;
            addView(page);page.setPivotX(0);page.setPivotY(0);
        }
        void margin(View v,int gap){((LinearLayout.LayoutParams)v.getLayoutParams()).topMargin=dp(gap);}
        void spacing(int level){
            int gap=10+level*3;
            page.setPadding(dp(20),0,dp(20),dp(gap));
            for(int i=0;i<page.getChildCount();i++)margin(page.getChildAt(i),gap);
            pad(bar,15,4+level);
            bar.setMinimumHeight(dp(50+4*level));
            for(Tile tile:tiles){
                int y=7+level*2;
                tile.box.setPadding(dp(18),dp(y),dp(13),dp(y));
                margin(tile.body,2+level);
                tile.number.getLayoutParams().height=dp(38+7*level);
                tile.art.getLayoutParams().width=tile.art.getLayoutParams().height=dp(40+4*level);
                tile.number.forceLayout();tile.art.forceLayout();
                ((View)tile.number.getParent()).forceLayout();tile.body.forceLayout();tile.box.forceLayout();
                ((View)tile.box.getParent()).forceLayout();
            }
        }
        void preview(int rows){
            for(int i=0;i<previews.size();i++)previews.get(i).setVisibility(i<2*rows-1?VISIBLE:GONE);
            more.setVisibility(total>rows?VISIBLE:GONE);
        }
        int natural(int width){
            page.forceLayout();
            page.measure(MeasureSpec.makeMeasureSpec(width,MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
            return page.getMeasuredHeight();
        }
        @Override protected void onMeasure(int ws,int hs){
            int w=MeasureSpec.getSize(ws),h=MeasureSpec.getSize(hs);
            setMeasuredDimension(w,h);
            if(w<=0||h<=0)return;
            if(w==lastW&&h==lastH){
                page.measure(MeasureSpec.makeMeasureSpec(page.getMeasuredWidth(),MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(page.getMeasuredHeight(),MeasureSpec.EXACTLY));
                return;
            }
            lastW=w;lastH=h;
            int rows=Math.min(3,total);
            // Choose the most rows that fit, then spend spare height on spacing.
            spacing(0);
            preview(rows);
            while(natural(w)>h&&rows>0)preview(--rows);
            for(int level=4;level>=0;level--){
                spacing(level);
                if(natural(w)<=h)break;
            }
            int needed=natural(w);
            // Very short windows or enlarged system text can exceed even compact spacing.
            float scale=Math.min(1f,(float)h/Math.max(1,needed));
            int width=Math.round(w/scale),height=Math.round(h/scale);
            int used=natural(width);
            // Spread extra room between modules, keeping the summary compact.
            int extra=Math.max(0,height-used)/page.getChildCount();
            for(int i=1;i<page.getChildCount();i++){
                LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)page.getChildAt(i).getLayoutParams();
                lp.topMargin+=extra;
            }
            page.setScaleX(scale);page.setScaleY(scale);
            page.forceLayout();
            page.measure(MeasureSpec.makeMeasureSpec(width,MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(height,MeasureSpec.EXACTLY));
        }
    }
    private View category(int res,String label,int n,String unit,Runnable click){
        LinearLayout box=row(true),top=row(false);
        raised(box,26);
        box.setPadding(dp(18),dp(17),dp(13),dp(16));
        flex(top,text(label,17,INK,true));
        top.addView(icon(R.drawable.home_chevron),dp(16),dp(16));
        stack(box,top,0);

        LinearLayout body=row(false),counts=row(true);
        TextView number=categoryNumber(n);
        if(res==R.drawable.home_notes)notesNumber=number;
        counts.addView(number,-1,dp(67));
        TextView caption=text(unit,12,MUTED,false);
        stack(counts,caption,1);
        flex(body,counts);
        ImageView art=icon(res);
        int size=dp(56);
        LinearLayout.LayoutParams placement=new LinearLayout.LayoutParams(size,size);
        placement.gravity=Gravity.BOTTOM;
        body.addView(art,placement);
        // Align visible ink, accounting for the different bottom insets in the 64-unit vectors.

        caption.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            float iconInset=art.getHeight()*10f/64f;
            Rect ink=new Rect();
            String labelText=caption.getText().toString();
            caption.getPaint().getTextBounds(labelText,0,labelText.length(),ink);
            int textInset=caption.getHeight()-caption.getBaseline()-ink.bottom;
            art.setTranslationY(Math.round(iconInset)-textInset);
        });
        stack(box,body,6);
        tiles.add(new Tile(box,body,counts.getChildAt(0),art));
        box.setOnClickListener(v->click.run());
        return box;
    }
    private TextView categoryNumber(int count){
        final int maxSize=38;
        TextView value=text(count < 0 ? "—" : String.valueOf(count),maxSize,INK,true);
        value.setMaxLines(1);
        value.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        value.setAutoSizeTextTypeUniformWithConfiguration(14,maxSize,1,android.util.TypedValue.COMPLEX_UNIT_DIP);
        return value;
    }
    private View progress(int remaining,int done,int total,int size){
        FrameLayout dial=new FrameLayout(a);
        dial.setBackground(new SoftSurface(dial,size/2,true));
        dial.addView(new View(a){
            final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas c){
                float mid=getWidth()/2f, radius=mid*.8f;
                pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(mid*.14f);
                pen.setColor(0xffd6ddd5);c.drawCircle(mid,mid,radius,pen);
                pen.setColor(ThemeUi.OLIVE);
                if(total>0)c.drawArc(mid-radius,mid-radius,mid+radius,mid+radius,-90,360f*done/total,false,pen);

                // Cast the centre disc shadow across the track, behind both labels.
                float disc = radius - pen.getStrokeWidth() / 2f;
                pen.setStyle(Paint.Style.FILL);
                pen.setColor(SoftSurface.BG);
                pen.setShadowLayer(dp(3), -dp(1), -dp(1), 0x99ffffff);
                c.drawCircle(mid, mid, disc, pen);
                pen.setShadowLayer(dp(4), dp(1), dp(3), 0x804c624c);
                c.drawCircle(mid, mid, disc, pen);
                pen.clearShadowLayer();
            }
        });
        LinearLayout center=row(true);center.setGravity(Gravity.CENTER);
        TextView value=text(String.valueOf(remaining),25,INK,true);
        value.setMaxLines(1);
        value.setGravity(Gravity.CENTER);
        value.setAutoSizeTextTypeUniformWithConfiguration(10,Math.round(size*.35f),1,android.util.TypedValue.COMPLEX_UNIT_DIP);
        center.addView(value,-1,dp(Math.round(size*.42f)));
        TextView caption=text("待办项",10,MUTED,false);
        caption.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP,10);
        caption.setGravity(Gravity.CENTER);
        center.addView(caption,-1,-2);
        int inner=dp(Math.round(size*.70f));
        dial.addView(center,new FrameLayout.LayoutParams(inner,inner,Gravity.CENTER));
        return dial;
    }
    private TextView action(String s,int color){
        TextView t=text(s,15,color,false);ThemeUi.button(t,false);t.setTextColor(color);pad(t,17,11);
        t.setGravity(Gravity.CENTER);return t;
    }
    private void confirm(List<TaskStore.Task> snapshot){
        int n=snapshot.size();
        Dialog dialog=new Dialog(a);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box=row(true);pad(box,24,24);
        GradientDrawable bg=new GradientDrawable();bg.setCornerRadius(dp(24));bg.setColor(0xfff1f4ef);
        box.setBackground(bg);
        TextView title=text("清理 "+n+" 项超时待办？",20,INK,true);
        title.setGravity(Gravity.CENTER);stack(box,title,0);
        TextView warning=text("将"+(n==2?"两":String.valueOf(n))+"项待办清理，无法恢复。",13,MUTED,false);
        warning.setGravity(Gravity.CENTER);stack(box,warning,4);
        LinearLayout buttons=row(false);
        TextView cancel=action("取消",INK),yes=action("确认清理",RED);
        buttons.addView(cancel);flex(buttons,new Space(a));buttons.addView(yes);
        stack(box,buttons,22);
        cancel.setOnClickListener(v->dialog.dismiss());
        yes.setOnClickListener(v->{
            dialog.dismiss();
            List<Long> removed=TaskStore.deleteOverdue(TaskStore.get(a).getWritableDatabase(),snapshot,System.currentTimeMillis());
            for(long id:removed){PhotoStore.clear(a,"t"+id);Reminders.dismiss(a,id);}
            Reminders.scheduleNext(a);refresh.run();
            Toast.makeText(a,"已清理 "+removed.size()+" 项超时待办",Toast.LENGTH_SHORT).show();
        });
        dialog.setContentView(box);dialog.show();
        Window w=dialog.getWindow();w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        w.setLayout(Math.min(dp(320),a.getWindowManager().getCurrentWindowMetrics().getBounds().width()-dp(40)),-2);
    }
}
