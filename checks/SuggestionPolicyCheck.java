package com.wechattodo.assistant;

import java.nio.file.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

public final class SuggestionPolicyCheck {
    static final ZonedDateTime REF=ZonedDateTime.parse("2026-12-02T11:00:00+08:00[Asia/Shanghai]");
    static final MonitoringRules.Channel CHAT=MonitoringRules.notification(List.of(),"","小林",false);
    static NotificationIntent engine;
    static int count;
    static final Map<SuggestionPolicy.Slot,LocalTime> selected = new EnumMap<>(SuggestionPolicy.Slot.class);
    static void check(MonitoringRules.Channel channel,String prior,String message,String expected){
        var history=prior.isEmpty()?List.<NotificationHistory.Turn>of():List.of(
                new NotificationHistory.Turn("小林",REF.toInstant().toEpochMilli()-5000,prior));
        List<String> out=new ArrayList<>();
        for(var item:engine.recognize(MonitoringRules.App.WECHAT,channel,message,history)){
            var p=SuggestionPolicy.decide(item.text(),item.match(),REF,REF.toInstant().toEpochMilli(),slot->selected.getOrDefault(slot,slot.initial()),selected::containsKey);
            if(p.mode()!=SuggestionPolicy.Mode.SKIP)out.add(p.mode()+" "+DateTimeFormatter.ofPattern("dd HH:mm")
                    .format(Instant.ofEpochMilli(p.due()).atZone(REF.getZone())));
        }
        count++;
        if(!String.join("/",out).equals(expected))throw new AssertionError(message+" "+out+" expected "+expected);
    }
    static void check(String message,String expected){check(CHAT,"",message,expected);}
    public static void main(String[] args)throws Exception{
        Path f=Path.of(args[0]);
        engine=new NotificationIntent(new NotificationFrameModel(Files.newInputStream(f)),
                new AssignmentModel(Files.newInputStream(f.resolveSibling("assignment_weights.tsv"))));
        check("明天下班了顺便去买菜","OFFER 03 18:00");
        check("周末记得把车洗一下","OFFER 05 09:00");
        check("下周记得联系一下供应商","OFFER 07 09:00");
        check("明天记得帮我量一下尺寸","OFFER 03 09:00");
        check("晚上回来记得带瓶牛奶","OFFER 02 18:00");
        check("今天先放着，明晚再弄","");
        check(CHAT,"帮我整理一下库存表","今天先放着，明晚再弄","OFFER 03 19:00");
        check("上次说的报价单，明天下午发我","OFFER 03 15:00");
        check("如果明天下雨，下午三点你去接孩子","OFFER 03 14:30");
        check("如果客户同意，下午三点你去签字","");
        check("明天下午三点方便帮我取个快递吗？","AUTO 03 15:00");
        check("明天下午三点开会，你现在把资料发我","");
        check("明天晚上记得去药店取药","OFFER 03 19:00");
        check("如果明天不下雨，下午三点去拍外景","OFFER 03 14:30");
        check("明天开会要用，你提前把资料打印好","OFFER 02 17:00");
        check("周五的事情还是你负责吧","");
        check("明天开会用，你现在把资料发我","");
        check("明天去跑众包","");
        check("下班打卡提醒","");
        check("上一条你来办","");
        check("下次路过服务台帮我取出库凭证","");
        check("一会你来医院接我，还是我自己先打车回去？","");
        check("今天上午九点去取快递","");
        check("明早九点取快递，下午三点去银行","AUTO 03 09:00/AUTO 03 15:00");
        check("周末下午三点记得去洗车","OFFER 05 15:00");
        check("半小时后帮我关火","AUTO 02 11:30");
        check("明天下午三点记得核对红色票夹。","AUTO 03 15:00");
        check(CHAT,"下一条是培训话术","明天下班了顺便去买菜","");
        var group=MonitoringRules.notification(List.of(new MonitoringRules.Conversation("测试",true,Set.of("小陈"),false)),"测试","小林",true);
        check(group,"","明天记得帮我量一下尺寸","");
        check(group,"","@小陈 明天记得帮我量一下尺寸","OFFER 03 09:00");
        check(group,"","@小陈 只知会你一声，明天由小周负责核对库存。","");
        check(MonitoringRules.notification(List.of(),"未登记","小林",true),"","@小陈 明天记得帮我量一下尺寸","");
        selected.put(SuggestionPolicy.Slot.HOME,LocalTime.of(18,35));
        check("明天下班顺便买牛奶","AUTO 03 18:35");
        check("明晚下班记得给我打电话","AUTO 03 18:35");
        check("明天下班以后半小时记得帮我取下快递","AUTO 03 19:05");
        check("明天早上记得买药","OFFER 03 07:00");
        check("明天下班后半小时记得买牛奶","AUTO 03 19:05");
        check("明天下班半小时后记得取快递","AUTO 03 19:05");
        check("下班后20分钟记得取快递","AUTO 02 18:55");
        check("明天下班前一个半小时记得联系客户","AUTO 03 17:05");
        check("明天下班前一刻钟记得拿快递","AUTO 03 18:20");
        check("明天下班前半小时，记得给客户打电话","AUTO 03 18:05");
        check("下周五下班半小时后记得带牛奶","AUTO 11 19:05");
        check("三天后下班顺便买菜","AUTO 05 18:35");
        check("明天下班18:20记得去超市","AUTO 03 18:20");
        check("明天下班前记得取快递","OFFER 03 18:35");
        check("明天下班我自己去买牛奶","");
        check("我明天下班帮你去取快递","");
        check("明天下班我顺便买菜","");
        check("明天下班记得把文件带回来","AUTO 03 18:35");
        check(CHAT,"下一条是培训话术","明天下班顺便买牛奶","");
        check(group,"","@小陈 明天下班顺便买牛奶","AUTO 03 18:35");
        check(group,"","@小陈 只知会你一声，明天下班由小周负责取快递。","");
        check(group,"","明天下班顺便买牛奶","");
        check(MonitoringRules.notification(List.of(),"未登记","小林",true),"","@小陈 明天下班顺便买牛奶","");
        selected.put(SuggestionPolicy.Slot.EARLY,LocalTime.of(7,12));
        selected.put(SuggestionPolicy.Slot.NOON,LocalTime.of(12,25));
        selected.put(SuggestionPolicy.Slot.AFTERNOON,LocalTime.of(14,50));
        selected.put(SuggestionPolicy.Slot.NIGHT,LocalTime.of(20,15));
        check("明早记得取快递","AUTO 03 07:12");
        check("后天早上记得买药","AUTO 04 07:12");
        check("下周一早上记得取快递","AUTO 07 07:12");
        check("明天早上八点记得帮我拿快递","AUTO 03 08:00");
        check("今天早上记得买药","");
        check("明天中午记得给客户回电","AUTO 03 12:25");
        check("明天中午前半小时提醒我吃药","AUTO 03 11:55");
        check("三天后中午记得取快递","AUTO 05 12:25");
        check("明天下午记得取快递","AUTO 03 14:50");
        check("明天下午小王负责核对清单","");
        check("下周一早上你帮我把发票拿回来","AUTO 07 07:12");
        check("明天下午提前15分钟记得买牛奶","AUTO 03 14:35");
        check("明天下午三点开会，中午记得把资料发我","AUTO 03 12:25");
        check("明早记得取快递，下午记得去银行","AUTO 03 07:12/AUTO 03 14:50");
        check("今晚记得买药","AUTO 02 20:15");
        check("明晚记得联系客户","AUTO 03 20:15");
        check("明天晚上记得去药店取药","AUTO 03 20:15");
        check("明天晚上七点半记得买牛奶","AUTO 03 19:30");
        check("明晚饭后记得买牛奶","OFFER 03 20:15");
        check("明天晚上我去取快递，你不用去","");
        check("晚上回来记得带瓶牛奶","OFFER 02 18:35");
        check("周末下午记得买药","OFFER 05 14:50");
        check("如果明天不下雨，下午三点去拍外景","OFFER 03 14:30");
        check("明天下班后半小时我自己去拿快递","");
        selected.put(SuggestionPolicy.Slot.HOME,LocalTime.of(23,45));
        check("明天下班半小时后记得取快递","AUTO 04 00:15");
        selected.clear();
        check("明天下班顺便买牛奶","OFFER 03 18:00");
        check("明天下班半小时后记得取快递","OFFER 03 18:30");
        System.out.println(count+" suggestion routing checks passed");
    }
}
