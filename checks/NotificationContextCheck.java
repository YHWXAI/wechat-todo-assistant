package com.wechattodo.assistant;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;

public final class NotificationContextCheck {
    private static final long NOW = 1_000_000L;
    private static NotificationHistory.Turn turn(String who, long offset, String text) {
        return new NotificationHistory.Turn(who, NOW + offset, text);
    }

    private static void check(boolean condition, String name) {
        if (!condition) throw new AssertionError(name);
    }

    public static void main(String[] args) throws Exception {
        var history = new NotificationHistory();
        var sample = turn("id:甲", -9000, "我扮前台，下面是培训用的示例。");
        var bridge = turn("id:甲", -5000, "我接着说。");
        var current = turn("id:甲", 0, "明早去库房把借书单取回来给我。");
        check(history.before("wx/1", "群A", List.of(), List.of(sample, bridge), NOW).get(1).equals(List.of(sample)), "同一快照");
        check(history.before("wx/1", "群A", List.of(), List.of(bridge, current), NOW).get(1).equals(List.of(sample, bridge)), "相同锚点才跨通知");
        check(history.before("wx/1", "群B", List.of(), List.of(current), NOW).get(0).isEmpty(), "不同会话");
        check(history.before("wx/1", "群A", List.of(sample), List.of(current), NOW).get(0).equals(List.of(sample)), "历史只供参考");
        var separate = turn("id:甲", 1000, "当时说的就麻烦你了。");
        check(history.before("wx/1", "群A", List.of(), List.of(separate), NOW+1000).get(0).isEmpty(), "同标题连续两次单条推送也不拼接");
        check(history.before("wx/1", "群A", List.of(turn("id:乙",-3000,"下一句举个例子")), List.of(current), NOW).get(0).isEmpty(), "换了发言人");
        check(history.before("wx/1", "群A", List.of(sample, turn("",-1000,"我的回复")), List.of(current), NOW).get(0).isEmpty(), "本人回复切断继承");
        check(history.before("wx/1", "群A", List.of(turn("id:甲",-301000,"下一句举例")), List.of(current), NOW).get(0).isEmpty(), "陈旧的前文");
        check(history.before("wx/1", "群A", List.of(sample, turn("id:甲",-1000,"[图片]")), List.of(current), NOW).get(0).isEmpty(), "缺少图片正文");
        check(history.before("wx/1","群A",List.of(turn("id:甲",1000,"乱序")),List.of(current),NOW).get(0).isEmpty(), "未来时间戳");
        history.before("wx/1","群A",List.of(sample),List.of(current),NOW);
        history.forget("wx/1");
        check(history.before("wx/1","群A",List.of(),List.of(current),NOW).get(0).isEmpty(),"撤下通知清空");
        var supplied = turn("id:甲", -180000, "下一句举例");
        check(history.before("wx/3", "群A", List.of(supplied), List.of(current), NOW, NotificationHistory.Source.WECHAT).get(0).equals(List.of(supplied)), "随本次通知附带三分钟前的历史");
        history.before("wx/4", "群A/shortcut", List.of(), List.of(sample), NOW-5000, NotificationHistory.Source.IDENTIFIED_WECHAT);
        check(history.before("wx/4", "群A/shortcut", List.of(), List.of(current), NOW, NotificationHistory.Source.IDENTIFIED_WECHAT).get(0).equals(List.of(sample)), "相同稳定会话和发言人的短时独立更新");
        history.before("wx/4", "群A/shortcut", List.of(), List.of(sample), NOW-5000, NotificationHistory.Source.WECHAT);
        check(history.before("wx/4", "群A/shortcut", List.of(), List.of(current), NOW, NotificationHistory.Source.IDENTIFIED_WECHAT).get(0).isEmpty(), "前一条缺身份不能衔接");
        history.before("wx/4", "群A/shortcut", List.of(), List.of(sample), NOW-5000, NotificationHistory.Source.IDENTIFIED_WECHAT);
        check(history.before("wx/4", "群B/shortcut2", List.of(), List.of(current), NOW, NotificationHistory.Source.IDENTIFIED_WECHAT).get(0).isEmpty(), "通知键重用于另一会话");
        history.before("wx/4", "群A/shortcut", List.of(), List.of(sample), NOW-5000, NotificationHistory.Source.IDENTIFIED_WECHAT);
        check(history.before("wx/4", "群A/shortcut", List.of(), List.of(turn("id:乙",0,"另一人")), NOW, NotificationHistory.Source.IDENTIFIED_WECHAT).get(0).isEmpty(), "独立更新不能跨发言人");
        history.before("wx/4", "群A/shortcut", List.of(), List.of(turn("id:甲",-31000,"已换话题")), NOW-31000, NotificationHistory.Source.IDENTIFIED_WECHAT);
        check(history.before("wx/4", "群A/shortcut", List.of(), List.of(current), NOW, NotificationHistory.Source.IDENTIFIED_WECHAT).get(0).isEmpty(), "独立更新超时");
        var model = new NotificationFrameModel(Files.newInputStream(Path.of(args[0])));
        var intent = new NotificationIntent(model);
        var direct=MonitoringRules.notification(List.of(),"","甲",false);
        var group=MonitoringRules.notification(List.of(new MonitoringRules.Conversation("群A",true,Set.of("阿黎"),false)),"群A","",true);
        check(intent.read(direct,current.body(),List.of(sample,bridge)).outcome()==NotificationIntent.Outcome.SKIP,"话术不能建单");
        var job=turn("id:甲",-9000,"下周六进场再布置。等那天到了你先帮我做这一项。");
        var now=turn("id:甲",-9000,"我正在举着，两只手都腾不开。");
        String action="帮我把海报架搬到靠墙那边。";
        check(intent.read(direct,action,List.of(job)).outcome()==NotificationIntent.Outcome.CREATE,"约好以后动手");
        check(intent.read(direct,action,List.of(now)).outcome()==NotificationIntent.Outcome.SKIP,"就地协作");
        check(intent.read(group,current.body(),List.of(turn("id:甲",-5000,"这一次交给@阿黎 负责。"))).outcome()==NotificationIntent.Outcome.CREATE,"群内移交");
        check(intent.read(group,current.body(),List.of(turn("id:甲",-5000,"这一次交给@阿文 负责。"))).outcome()==NotificationIntent.Outcome.SKIP,"归属他人");
        check(intent.read(direct,"那你按刚才说的办就行。",List.of()).outcome()==NotificationIntent.Outcome.SKIP,"缺前文跳过");
        check(intent.read(direct,"明天下午记得帮我量一下写字台的尺寸。",List.of()).outcome()==NotificationIntent.Outcome.CREATE,"自足通知无需前文");
        check(!NotificationIntent.candidates(direct,"明早五点记得做早饭。",intent.read(direct,"明早五点记得做早饭。",List.of())).isEmpty(),"独立入口");
        check(intent.read(direct,"现在就帮我把门帘挪开，明天拍照要用。",List.of()).outcome()==NotificationIntent.Outcome.SKIP,"用途时间");
        var zone = ZoneId.of("Asia/Shanghai");
        var beforeMidnight = ZonedDateTime.of(2026, 11, 21, 23, 59, 55, 0, zone);
        long posted = beforeMidnight.toInstant().toEpochMilli();
        var schedule = new NotificationHistory.Turn("id:甲", posted, "明晚七点进场再布置。等那天到了你先帮我做这一项。");
        var afterMidnight = new NotificationHistory.Turn("id:甲", posted + 10_000, action);
        var preceding = history.before("wx/2", "甲", List.of(schedule), List.of(afterMidnight), posted + 10_000).get(0);
        var reading = intent.read(direct, action, preceding);
        var cards = NotificationIntent.candidates(direct, action, reading);
        check(cards.size() == 1 && cards.get(0).reference() == posted, "跨午夜使用预约消息自己的日期");
        var candidate = cards.get(0);
        var due = candidate.match().dueAt(Instant.ofEpochMilli(candidate.reference()).atZone(zone));
        check(ZonedDateTime.of(2026, 11, 22, 19, 0, 0, 0, zone).toInstant().toEpochMilli() == due,
                "明晚七点不因末句在零点后而多推一天");
        check(NotificationIntent.candidates(direct, current.body(), intent.read(direct, current.body(), List.of(sample))).isEmpty(),
                "示范不得产生可保存的卡片");
        check(history.before("wx/anon", "群A", List.of(sample), List.of(turn("", 0, action)), NOW).get(0).isEmpty(),
                "群内只有显示名称时切断归属继承");
        check(intent.read(direct, "你收到了一条新消息", List.of(schedule)).outcome() == NotificationIntent.Outcome.SKIP,
                "有前文也不能替没有正文的末句建单");
        System.out.println("NotificationContextCheck passed");
    }
}
