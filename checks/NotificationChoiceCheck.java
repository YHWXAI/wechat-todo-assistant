package com.wechattodo.assistant;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Set;

public final class NotificationChoiceCheck {
    static final ZonedDateTime NOW = ZonedDateTime.of(2026,11,30,11,0,0,0,ZoneId.of("Asia/Shanghai"));
    static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("MM-dd HH:mm");

    private static void card(String original, String text, Long due, String time, String required, String excluded) {
        String at = due == null ? "-" : FORMAT.format(Instant.ofEpochMilli(due).atZone(NOW.getZone()));
        if (!at.equals(time) || !text.contains(required) || !excluded.isEmpty() && text.contains(excluded)) {
            throw new AssertionError(original + " => " + text + " @ " + at);
        }
    }

    private static void check(NotificationIntent intent, String message, boolean create, String time,
                              String required, String excluded) {
        var contact = MonitoringRules.notification(List.of(), "", "打卡", false);
        var cards = NotificationIntent.candidates(contact,message,intent.read(contact,message,List.of()));
        if (cards.size() != (create ? 1 : 0)) throw new AssertionError("通知 " + message + " => " + cards);
        if (create) card(message,cards.get(0).text(),cards.get(0).match().dueAt(NOW),time,required,excluded);
        var decision = MonitoringRules.clipboard(message);
        if ((decision.action() == RecipientRules.Action.AUTO) != create) throw new AssertionError("剪贴板 " + message + " => " + decision);
        if (create) {
            var task = TaskRules.notificationTask(decision.text());
            card(message,decision.text(),TaskRules.clipboardDeadline(decision.text(),task,NOW,NOW.toInstant().toEpochMilli()),time,required,excluded);
        }
    }

    public static void main(String[] args) throws Exception {
        var intent = new NotificationIntent(new NotificationFrameModel(Files.newInputStream(Path.of(args[0]))));
        if (args.length > 1) {
            int failed = 0, count = 0;
            for (String line : Files.readAllLines(Path.of(args[1]))) {
                String[] f = line.split("\t",3);
                try { check(intent,f[2],f[0].equals("1"),f[1],"",""); }
                catch (AssertionError e) { failed++; System.out.println(e.getMessage()); }
                count++;
            }
            if (failed > 0) throw new AssertionError(failed+" of "+count+" failed");
            System.out.println(count+" held-out messages passed on both paths");
            return;
        }
        check(intent,"下班打卡提醒",false,"-","","");
        check(intent,"一会你来医院接我，还是我自己先打车回去？",false,"-","","");
        check(intent,"一会你来医院接我还是我自己先打车回去",false,"-","","");
        check(intent,"明天下午六点提醒我打卡。",true,"12-01 18:00","打卡","");
        check(intent,"还是你来医院接我吧，下午五点到门口。",true,"11-30 17:00","接我","");
        check(intent,"下午五点你来医院接我，从东门还是西门进都行。",true,"11-30 17:00","接我","");
        check(intent,"明早九点帮我确认一下，是我打车还是你来接。",true,"12-01 09:00","确认","");
        check(intent,"你来接我还是我打车？另外，晚上八点记得发票据给我。",true,"11-30 20:00","发票据","接我");
        check(intent,"下班打卡提醒。另外，明早九点请把考勤异常名单发给我。",true,"12-01 09:00","异常名单","下班打卡提醒");
        check(intent,"下班打卡提醒：明早九点请把考勤异常名单发给我。",true,"12-01 09:00","异常名单","打卡提醒");
        check(intent,"明早九点把表发我，剩下的还是我自己去办吧。",true,"12-01 09:00","把表发我","");
        check(intent,"刚才那条不用做了。",false,"-","","");
        check(intent,"取消“明早八点去北门取临时证。”",false,"-","","");
        check(intent,"“明早八点去北门取临时证。”取消。",false,"-","","");
        check(intent,"取消“明早八点去南门取临时证。”另外，今晚九点记得把证件照发给我。",true,"11-30 21:00","证件照","临时证");
        var group=MonitoringRules.notification(List.of(new MonitoringRules.Conversation("群",true,Set.of("阿青"),false)),"群","",true);
        String other="@小何 你来接我还是我打车？明早九点记得发票据给我。";
        if (!NotificationIntent.candidates(group,other,intent.read(group,other,List.of())).isEmpty())
            throw new AssertionError("another recipient acquired by cleanup");
        String option="明天帮我把箱子搬来，还是我自己开车取？";
        var prior=List.of(new NotificationHistory.Turn("甲",NOW.toInstant().toEpochMilli()-5000,"明晚七点进场再布置。等那天到了你先帮我做这一项。"));
        var ch=MonitoringRules.notification(List.of(),"","甲",false);
        if(!NotificationIntent.candidates(ch,option,intent.read(ch,option,prior)).isEmpty())
            throw new AssertionError("context turned an option into a task");
        if(!TaskRules.assignmentText("下班提醒",true).isEmpty() || !TaskRules.assignmentText("明早八点帮我打卡。",true).contains("帮我"))
            throw new AssertionError("service title filtering");
        System.out.println("Screenshot and contrast checks passed");
    }
}
