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
        Path frames = Path.of(args[0]);
        var resolver = new NotificationIntent(new NotificationFrameModel(Files.newInputStream(frames)),
                new AssignmentModel(Files.newInputStream(frames.resolveSibling("assignment_weights.tsv"))));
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
        assertDecision(resolver, privateChat, "明天下午去前台取样的事还没定，等消息吧。", no, false);
        assertDecision(resolver, privateChat, "“明早九点请去仓库收货”可以作为培训的回复范本。", no, false);
        assertDecision(resolver, privateChat, "明早九点请你确认是前台送货还是小刘去领。", no, true);
        assertDecision(resolver, group, "@所有人 周四下午三点每人把借用表交给前台。", no, true);
        assertDecision(resolver, group, "@小陈 明早十点到货的是老王，大家知道一下。", no, false);
        assertDecision(resolver, group, "@小陈 下周三上午十点帮我问问仓库还有多少卷纸。", no, true);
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
        var unknown = MonitoringRules.notification(List.of(), "其他群", "", true);
        var wx = MonitoringRules.App.WECHAT;
        for (String message : List.of("明早九点请提交清单", "@所有人 明早九点请各自提交清单",
                "@小陈老师 明早九点请提交清单", "例子是“@小陈 明早九点请提交清单”",
                "@小陈 只知会你，明早九点由小张负责提交清单。", "@小张 明早九点提交清单。@小陈 你免交。")) {
            if (!resolver.recognize(wx, group, message, no).isEmpty()) throw new AssertionError(message);
            checks++;
        }
        String request = "@小陈 明早九点能不能帮我把清单交到前台？";
        if (!resolver.recognize(wx, unknown, request, no).isEmpty()
                || resolver.recognize(wx, group, request, no).size() != 1) throw new AssertionError(request);
        var prep = resolver.recognize(wx, privateChat, "明天下午三点碰头，你两点半先把名单发我。", no);
        if (prep.size() != 1 || !Long.valueOf(reference.plusDays(1).withHour(14).withMinute(30)
                .toInstant().toEpochMilli()).equals(prep.get(0).match().dueAt(reference))) throw new AssertionError(prep);
        var split = resolver.recognize(wx, group, "@小陈 明早九点请提交名单，明天下午四点帮我寄合同。", no);
        if (split.size() != 2) throw new AssertionError(split);
        var quarter = resolver.recognize(wx, group, "@小陈 明天下午四点碰头，你三点一刻先帮我核对有没有漏单。", no);
        if (quarter.size() != 1 || !Long.valueOf(reference.plusDays(1).withHour(15).withMinute(15)
                .toInstant().toEpochMilli()).equals(quarter.get(0).match().dueAt(reference))) throw new AssertionError(quarter);
        if (!WeChatPreviewHistory.foreignSender("老张：明天九点请去取件", "未登记群")
                || WeChatPreviewHistory.foreignSender("明天14:30请去取件", "老张")) throw new AssertionError("发送人与时刻");
        checks += 2;
        checks += 3;
        System.out.println(checks+" evidence checks passed");
    }
}
