package com.wechattodo.assistant;

import java.time.*;

public class VoiceDraftCheck {
    static final ZonedDateTime NOW=ZonedDateTime.parse("2026-12-07T21:05:00+08:00[Asia/Shanghai]");
    static VoiceDraft parse(String text){return VoiceDraft.parse(text,null,NOW);}
    public static void main(String[] args){
        String raw="明天早上8点提醒我拿快递";
        VoiceDraft d=parse(raw);
        assert d.type.equals("TASK")&&d.title.equals("拿快递")&&d.body.equals(raw):d.title;
        assert d.due==NOW.plusDays(1).withHour(8).withMinute(0).toInstant().toEpochMilli();
        d=parse("明天下午三点半，提醒我给客户发报价单。");
        assert d.type.equals("TASK")&&d.title.equals("给客户发报价单"):d.title;
        assert d.due==NOW.plusDays(1).withHour(15).withMinute(30).toInstant().toEpochMilli();
        assert parse("买菜").due==null;
        for(String example : new String[]{"给客户发报价单","买牛奶","日常待办：寄合同","工作待办：取快递"}){
            assert parse(example).type.equals("TASK") : example;
            assert VoiceDraft.parse(example,"TASK",NOW).type.equals("TASK") : example;
        }
        assert parse("今天早上八点拿快递").due==null;
        assert parse("十分钟后提醒我关火").due==NOW.plusMinutes(10).toInstant().toEpochMilli();
        d=parse("记一条笔记，明天下午三点的会议改到线上");
        assert d.type.equals("NOTES")&&d.due==null&&d.body.startsWith("明天");
        assert VoiceDraft.parse(raw,"NOTES",NOW).due==null;
        d=parse("午休倒计时二十五分钟");
        assert d.type.equals("TIMER")&&d.seconds==1500&&d.title.equals("午休"):d.title;
        assert parse("倒计时一个半小时三十秒").seconds==5430;
        assert parse("倒计时两天三小时").seconds==183600;
        assert parse("倒计时到明天早上八点").target==parse(raw).due;
        assert !parse("倒计时").warning.isEmpty();
        d=parse("每天晚上八点半提醒我吃药");
        assert d.type.equals("REPEAT")&&d.kind==0&&d.hour==20&&d.minute==30&&d.title.equals("吃药"):d.title;
        d=parse("每周一到周五早上九点开会");
        assert d.kind==1&&d.mask==31&&d.hour==9&&d.title.equals("开会"):d.title;
        assert parse("每周二、周四下午三点游泳").mask==10;
        assert parse("每周末早上八点跑步").mask==96;
        d=parse("每月十五号上午十点交房租");
        assert d.kind==2&&d.day==15&&d.title.equals("交房租"):d.title;
        d=parse("每年五月十二日早上七点提醒我买花");
        assert d.kind==3&&d.month==5&&d.day==12&&d.title.equals("买花"):d.title;
        assert !parse("每年2月31日提醒我").warning.isEmpty();
        assert parse("明天早上 ８：００，提醒我拿快递").due.equals(parse(raw).due);
        assert parse("明天下午三点提醒我提交工作日报").type.equals("TASK");
        assert VoiceDraft.parse("笔记本型号是 A12","NOTES",NOW).body.equals("笔记本型号是 A12");
        assert !VoiceDraft.parse("浇花","REPEAT",NOW).hasClock;
        assert parse("从明天开始每天早上七点提醒我吃药").start.equals(NOW.toLocalDate().plusDays(1));
        System.out.println("Voice draft checks passed");
    }
}
