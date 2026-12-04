package com.wechattodo.assistant;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Short-lived context for WeChat's single-line notification replacements. */
final class WeChatPreviewHistory {
    private static final long WINDOW_MS = 30_000L;
    private static final int MAX_KEYS = 32;
    private static final Pattern COUNT = Pattern.compile("^[\\[［]([0-9０-９]{1,5})\\s*条(?:消息)?[\\]］]\\s*");
    private static final Pattern SENDER = Pattern.compile("^([^:：\\r\\n]{1,120})[:：]\\s*");

    record Line(int count, String sender, String body) {
        static Line parse(String raw, boolean knownGroup) {
            Matcher number = COUNT.matcher(raw);
            boolean numbered = number.find();
            int count = numbered ? Integer.parseInt(number.group(1)) : 0;
            String content = numbered ? raw.substring(number.end()) : raw;
            Matcher author = SENDER.matcher(content);
            if ((numbered || knownGroup) && author.find()) {
                return new Line(count, MonitoringRules.normalize(author.group(1)), content.substring(author.end()).strip());
            }
            return new Line(count, "", content);
        }
    }

    // Some unregistered groups expose only a title and "speaker: message".
    // Do not interpret a clock (e.g. 14:30) or a URL as a speaker.
    static boolean foreignSender(String raw, String title) {
        String content = COUNT.matcher(raw).replaceFirst("");
        if (content.startsWith("[有人@我]") || content.startsWith("[有人提到了我]")
                || content.matches("(?s).*@[^@\\n]{1,40}\u2005.*")) return true;
        Matcher prefix = SENDER.matcher(content);
        if (!prefix.find()) return false;
        String name = MonitoringRules.normalize(prefix.group(1));
        return !name.equals(title) && !TaskRules.hasSchedule(name) && !(name.matches(".*[0-9]{1,2}$") && content.substring(prefix.end()).matches("[0-9]{2}.*")) && !name.matches(".*[，。！？,!?].*")
                && !name.matches("https?|提醒|时间|地址|地点|注意|任务|备注|通知|截止时间");
    }

    private record Entry(String title, String sender, boolean group, Line line, long time,
                         List<NotificationHistory.Turn> prior) {}
    private final LinkedHashMap<String, Entry> recent = new LinkedHashMap<>();

    void forget(String key) { recent.remove(key); }
    void clear() { recent.clear(); }

    List<NotificationHistory.Turn> before(String key, String title, boolean group, Line line, long posted) {
        recent.values().removeIf(row -> posted < row.time || posted - row.time > WINDOW_MS);
        Entry last = recent.remove(key);
        boolean plainFirst = !group && line.count == 0 && line.sender.isEmpty() && !SENDER.matcher(line.body).find();
        String sender = plainFirst ? title : line.sender;
        if (key.isBlank() || title.isBlank() || sender.isBlank() || (!group && !sender.equals(title))
                || !NotificationHistory.readable(line.body) || line.body.contains("\n")) return List.of();

        boolean same = last != null && last.group == group && last.title.equals(title) && last.sender.equals(sender);
        if (same && last.line.equals(line)) {
            recent.put(key, last);
            return last.prior;
        }
        // WeChat often omits the counter on the first message. Only [2条] can anchor it.
        boolean contiguous = same && line.count == Math.max(1, last.line.count) + 1;
        List<NotificationHistory.Turn> prior = contiguous
                ? List.of(new NotificationHistory.Turn(sender, last.time, last.line.body)) : List.of();
        if (recent.size() >= MAX_KEYS) recent.remove(recent.keySet().iterator().next());
        recent.put(key, new Entry(title, sender, group, line, posted, prior));
        return prior;
    }
}
