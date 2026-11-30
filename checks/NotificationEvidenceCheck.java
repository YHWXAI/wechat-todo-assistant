package com.wechattodo.assistant;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

public final class NotificationEvidenceCheck {
    private static int checks;
    private static void assertDecision(NotificationIntent resolver, MonitoringRules.Channel ch, String body,
                                       List<NotificationHistory.Turn> context, boolean expected) {
        var reading = resolver.read(ch, body, context);
        boolean created = !NotificationIntent.candidates(ch, body, reading).isEmpty();
        checks++;
        if (created != expected) throw new AssertionError(body + " => " + reading + " expected " + expected);
    }
    public static void main(String[] args) throws Exception {
        var resolver=new NotificationIntent(new NotificationFrameModel(Files.newInputStream(Path.of(args[0]))));
        var privateChat=MonitoringRules.notification(List.of(),"","小余",false);
        var group=MonitoringRules.notification(List.of(new MonitoringRules.Conversation("交接",true,Set.of("小陈"),false)),"交接","对方",true);
        var no=List.<NotificationHistory.Turn>of();
        assertDecision(resolver,privateChat,"劳驾帮我量下置物柜有多深，等你数。",no,true);
        assertDecision(resolver,privateChat,"帮我把这份文案润色一下发给我。",no,true);
        assertDecision(resolver,privateChat,"举个例子，帮我把这份文案润色一下发给我。",no,false);
        assertDecision(resolver,privateChat,"桌子的尺寸已经量完啦。",no,false);
        assertDecision(resolver,privateChat,"快把置物柜往门边挪一点。",no,false);
        assertDecision(resolver,privateChat,"明天再帮我把置物柜移到书房。",no,true);
        assertDecision(resolver,group,"@所有人 明天请登记借用单据，@小陈 你这次免填。",no,false);
        assertDecision(resolver,group,"@所有人 周一请各自登记借用单据，包括@小陈 。",no,true);
        assertDecision(resolver,group,"@小岳 明天帮我量一下柜子的深度，@小陈 仅知悉。",no,false);
        assertDecision(resolver,privateChat,"下次去服务台的时候，请帮我取回手提秤的出库凭证。",no,false);
        assertDecision(resolver,privateChat,"你下班回来顺便帮我取一下楼下的快递。",no,false);
        assertDecision(resolver,privateChat,"下次去服务台的时候，记得取回明天下午三点那场会的凭证。",no,false);
        assertDecision(resolver,group,"@小陈 路过档案室记得取借用凭证。",no,false);
        assertDecision(resolver,privateChat,"帮我量一下门框尺寸，顺便拍照。",no,true);
        assertDecision(resolver,privateChat,"昨天楼下人挺多。下次去服务台时请帮我取回单据。",no,false);
        String scheduled = "明天下午三点去服务台的时候，请帮我取回手提秤的出库凭证。";
        var reference = java.time.ZonedDateTime.parse("2026-11-30T11:00+08:00");
        var expectedDue = reference.plusDays(1).withHour(15).toInstant().toEpochMilli();
        for (var ch : List.of(privateChat,group)) {
            String message = ch == group ? "@小陈 " + scheduled : scheduled;
            var cards = NotificationIntent.candidates(ch,message,resolver.read(ch,message,no));
            if (cards.size() != 1 || !cards.get(0).text().contains("取回")
                    || !Long.valueOf(expectedDue).equals(cards.get(0).match().dueAt(reference))) {
                throw new AssertionError("有时间的顺路交办 " + cards);
            }
            checks++;
        }
        System.out.println(checks+" evidence checks passed");
    }
}
