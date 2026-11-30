package com.wechattodo.assistant;

import java.util.List;

final class WeChatPreviewHistoryCheck {
    private static final long POST = 1_900_000_000_000L;

    private static List<NotificationHistory.Turn> read(WeChatPreviewHistory history, String title,
                                                        boolean group, String raw, long delta) {
        var line = WeChatPreviewHistory.Line.parse(raw, group);
        return history.before("key", title, group, line, POST + delta);
    }

    private static void require(boolean condition, String scenario) {
        if (!condition) throw new AssertionError(scenario);
    }

    public static void main(String[] args) {
        var history = new WeChatPreviewHistory();
        String example = "这段是演示，先听我说。";
        String action = "明晚请把名单发来。";
        var second = "[2条] 甲: " + action;
        require(read(history, "甲", false, example, 0).isEmpty(), "first preview");
        var before = read(history, "甲", false, second, 5000);
        require(before.size() == 1 && before.get(0).body().equals(example), "unnumbered first");
        require(read(history, "甲", false, second, 8000).equals(before), "refresh");
        require(read(history, "甲", false, "[5条]甲: 另一项", 9000).isEmpty(), "gap");
        require(read(history, "乙", false, "[6条]乙: 另一项", 10000).isEmpty(), "different private contact");
        require(read(history, "群", true, "甲：" + example, 11000).isEmpty(), "first group preview");
        require(read(history, "群", true, second, 11500).size() == 1, "identified group sender");
        require(read(history, "群", true, "[3条]乙: 另一项", 12000).isEmpty(), "another speaker");
        require(read(history, "群", true, "[4条]乙: 你收到了一条新消息", 12500).isEmpty(), "redacted event");
        require(read(history, "群", true, "[5条]乙: 另一项", 13000).isEmpty(), "no bridge over redaction");
        require(read(history, "群", true, "[6条]乙: 另一项", 50000).isEmpty(), "timeout");
        history.forget("key");
        require(read(history, "群", true, "[7条]乙: 另一项", 51000).isEmpty(), "notification removed");
        history.clear();
        require(read(history, "群", true, "[8条]乙: 另一项", 52000).isEmpty(), "listener disconnected");
        System.out.println("WeChat preview lifecycle checks passed");
    }
}
