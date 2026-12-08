package com.wechattodo.assistant;

import java.time.*;
import java.util.regex.*;

/** Parsing only. A draft never schedules an alarm or writes to storage. */
final class VoiceDraft {
    static final String N="[0-9零〇一二两三四五六七八九十]{1,6}";
    private static final Pattern NOTE=Pattern.compile("^(?:请|帮我|给我)*(?:记(?:一条|一篇|个|一下)?笔记|(?:新增|新建|添加|保存)(?:一条|一篇|个)?笔记|笔记|记录一下)");
    private static final Pattern TIMER=Pattern.compile("倒计时|计时器|开始计时|定时器|^计时|计时$");
    private static final Pattern REPEAT=Pattern.compile("每天|每日|每晚|每早|每个?工作日|工作日(?!报)|每个?(?:周|星期|月|年)|固定提醒|固定待办");
    private static final Pattern LENGTH=Pattern.compile("("+N+"|半)(?:个)?(半)?(天|小时|钟头|分钟|分(?!钟)|秒钟?)");
    private static final Pattern MONTH=Pattern.compile("("+N+")月");
    private static final Pattern DAY=Pattern.compile("("+N+")[号日]");
    private static final Pattern WEEK=Pattern.compile("(?:每个?)?(?:星期|周)([一二三四五六日天1-7](?:(?:、|和|到|至|,|，)?(?:星期|周)?[一二三四五六日天1-7])*)");
    String type,title,body,warning="";
    boolean hasFrequency,hasClock,hasStart;
    Long due;
    long seconds,target;
    int kind,mask,month,day,hour=8,minute;
    LocalDate start;

    static VoiceDraft parse(String raw,String forced,ZonedDateTime now){
        VoiceDraft d=new VoiceDraft();
        String text=raw.strip();
        String s=java.text.Normalizer.normalize(text,java.text.Normalizer.Form.NFKC).replaceAll("[ \\t]+(?=[点时分秒年月日号])","").replace('：',':');
        s=s.replaceAll("(?<=[早晚上下午点时]) +(?=[0-9一二三四五六七八九十两])","");
        d.type=forced!=null?forced:NOTE.matcher(s).find()?"NOTES":TIMER.matcher(s).find()?"TIMER":
                REPEAT.matcher(s).find()?"REPEAT":s.startsWith("工作待办")?"WORK":s.startsWith("日常待办")?"DAILY":
                TaskCategory.classify(s,null).name();
        d.body=text;
        if(d.type.equals("NOTES")){
            String note=forced!=null?text:NOTE.matcher(text).replaceFirst("").replaceFirst("^[，,:：\\s]+","");
            if(!note.isBlank())d.body=note;
            d.title=new ImportText(d.body,null).title();
            return d;
        }
        d.start=now.toLocalDate();
        String action=s.strip().replaceFirst("^(?:请|帮我|给我|设置|添加|新建|一条|日常待办|工作待办|固定提醒|固定待办|提醒我|记得|在|，|,|:|\\s)+","");
        if(d.type.equals("REPEAT"))action=d.repeat(action,now);
        else if(d.type.equals("TIMER"))action=d.timer(action,now);
        else {
            Long at=new TaskRules.Match(s,"").dueAt(now);
            if(at!=null&&at>now.toInstant().toEpochMilli())d.due=at;
            if(d.due==null)d.warning="未确定未来时间，可在保存前设置提醒";
            else if(!TaskRules.precise(s))d.warning="使用建议时间，请核对";
        }
        action=TaskRules.voiceAction(action).replaceFirst("^[，,:\\s]*(?:请|记得|提醒我|叫我|帮我|要|，|,|:|\\s)*","").replaceFirst("[。！!，,\\s]+$","");
        d.title=action.isBlank()?(d.type.equals("TIMER")?"":text):new ImportText(action,null).title();
        return d;
    }

    private String timer(String s,ZonedDateTime now){
        String clean=TIMER.matcher(s.replaceFirst("^一个(?=倒计时)","")).replaceAll("").replaceFirst("^(?:设置|为|，|:| |的)+","");
        Long at=new TaskRules.Match(clean,"").dueAt(now);
        if(TaskRules.voiceClock(clean)||(!LENGTH.matcher(clean).find()&&TaskRules.hasSchedule(clean))){
            if(at!=null&&at>now.toInstant().toEpochMilli())target=at;
        }else{
            Matcher m=LENGTH.matcher(clean);
            try{
                while(m.find()){
                    long unit=switch(m.group(3)){case "天"->86400;case "小时","钟头"->3600;case "分钟","分"->60;default->1;};
                    seconds+=m.group(1).equals("半")?unit/2:unit*SpokenNumber.number(m.group(1));
                    if(m.group(2)!=null)seconds+=unit/2;
                }
            }catch(NumberFormatException invalid){seconds=0;}
        }
        if(seconds>=864000000L||target-now.toInstant().toEpochMilli()>=864000000000L){seconds=target=0;}
        if(seconds==0&&target==0)warning="未识别计时时长，请手动设置";
        return (target>0?clean:LENGTH.matcher(clean).replaceAll("")).replaceFirst("^(?:到|至|为|后|的|时间|设置|一个)+","");
    }

    private String repeat(String s,ZonedDateTime now){
        hasFrequency=REPEAT.matcher(s).find();
        hasStart=s.matches(".*(?:今天|明天|明早|明晚|后天).*");
        if(s.contains("后天"))start=start.plusDays(2);
        else if(s.contains("明天")||s.contains("明早")||s.contains("明晚"))start=start.plusDays(1);
        month=start.getMonthValue();day=start.getDayOfMonth();
        String clock=s.replace("每晚","晚上").replace("每早","早上");
        Matcher week=WEEK.matcher(clock);
        if(clock.contains("工作日")){kind=1;mask=31;}
        else if(clock.contains("每周末")||clock.contains("每个周末")){kind=1;mask=96;clock=clock.replaceAll("每个?周末","");}
        else if(week.find()){
            kind=1;int last=-1;boolean range=false;
            for(char c:week.group(1).toCharArray()){
                if(c=='到'||c=='至'){range=true;continue;}
                int i="一二三四五六日".indexOf(c);
                if(c=='天')i=6;
                if(c>='1'&&c<='7')i=c-'1';
                if(i<0)continue;
                if(range&&last>=0)for(int j=last;j!=i;j=(j+1)%7)mask|=1<<j;
                mask|=1<<i;last=i;range=false;
            }
            clock=week.replaceFirst("");
        }else if(clock.matches(".*每个?[年月].*")){
            kind=clock.contains("年")?3:2;
            Matcher m=MONTH.matcher(clock),d=DAY.matcher(clock);
            try{
                if(kind==3){if(!m.find())throw new DateTimeException("month");month=SpokenNumber.number(m.group(1));}
                if(kind==2&&clock.contains("最后一天"))day=0;
                else {if(!d.find())throw new DateTimeException("day");day=SpokenNumber.number(d.group(1));MonthDay.of(kind==3?month:1,day);}
            }catch(IllegalArgumentException|DateTimeException e){month=day=1;warning="请核对重复日期";}
            clock=MONTH.matcher(d.replaceFirst("")).replaceFirst("").replace("最后一天","");
        }else if(clock.contains("每周")||clock.contains("每星期")){kind=1;warning="请选择星期";}
        clock=REPEAT.matcher(clock).replaceFirst("").replaceFirst("^从?(?:明天|今天|后天)开始","").replaceFirst("^[，,：: ]+","");
        LocalTime time=TaskRules.voiceTime(clock,now);
        if(time==null)warning="请核对重复日期和提醒时间";
        else {hasClock=true;hour=time.getHour();minute=time.getMinute();}
        return clock;
    }
}
