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
    static void check(MonitoringRules.Channel channel,String prior,String message,String expected){
        var history=prior.isEmpty()?List.<NotificationHistory.Turn>of():List.of(
                new NotificationHistory.Turn("小林",REF.toInstant().toEpochMilli()-5000,prior));
        List<String> out=new ArrayList<>();
        for(var item:engine.recognize(MonitoringRules.App.WECHAT,channel,message,history)){
            var p=SuggestionPolicy.decide(item.text(),item.match(),REF,REF.toInstant().toEpochMilli(),SuggestionPolicy.Slot::initial);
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
        System.out.println(count+" suggestion routing checks passed");
    }
}
