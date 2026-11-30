package com.wechattodo.assistant;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

// Ephemeral provenance of structured messages. A contact name or a short time gap
// alone cannot establish continuity between two notification updates.
final class NotificationHistory {
    static final long MAX_GAP_MS = 120_000L;
    // Explicit MessagingStyle history accompanies the current notification. Cached rows have weaker provenance.
    private static final long SUPPLIED_HISTORY_MS = 300_000L;
    private static final long SEPARATE_POST_MS = 30_000L;
    private static final int MAX_THREADS = 32;
    private static final int MAX_TURNS = 3;

    record Turn(String speaker, long time, String body) {
        boolean usable(long posted, long window) {
            return !speaker.isEmpty() && readable(body) && time > 0 && time <= posted && posted - time <= window;
        }
    }

    static boolean readable(String text) {
        String body = text.strip();
        return !body.isEmpty() && body.length() < 2000 && !body.endsWith("…") && !body.endsWith("...")
                && !body.matches("(?:\\[(?:图片|语音|视频|文件|表情|动画表情)\\]|(?:你|您)?(?:收到|有)(?:了)?(?:一|[0-9]+)条新?消息)[。.!]?");
    }

    enum Source { STANDARD, WECHAT, IDENTIFIED_WECHAT }

    private record Snapshot(String conversation, long posted, List<Turn> tail, boolean identified) {}
    private final LinkedHashMap<String, Snapshot> recent = new LinkedHashMap<>();

    void forget(String key) { recent.remove(key); }
    void clear() { recent.clear(); }

    List<List<Turn>> before(String key, String conversation, List<Turn> historic, List<Turn> current, long posted) {
        return before(key, conversation, historic, current, posted, Source.STANDARD);
    }

    List<List<Turn>> before(String key, String conversation, List<Turn> historic, List<Turn> current,
                            long posted, Source source) {
        boolean identified = source == Source.IDENTIFIED_WECHAT;
        long suppliedWindow = source == Source.STANDARD ? MAX_GAP_MS : SUPPLIED_HISTORY_MS;
        var result = new ArrayList<List<Turn>>(current.size());
        recent.values().removeIf(s -> posted - s.posted > MAX_GAP_MS || posted < s.posted);
        Snapshot saved = recent.remove(key);
        if (current.isEmpty()) return result;
        var tail = new ArrayList<Turn>(MAX_TURNS);
        Turn first = historic.isEmpty() ? current.get(0) : historic.get(0);
        if (!conversation.isEmpty() && saved != null && conversation.equals(saved.conversation) && first.usable(posted, MAX_GAP_MS)) {
            int overlap = saved.tail.indexOf(first);
            if (overlap >= 0) {
                tail.addAll(saved.tail.subList(0, overlap));
            } else if (historic.isEmpty() && identified && saved.identified && posted - saved.posted <= SEPARATE_POST_MS) {
                Turn last = saved.tail.get(saved.tail.size() - 1);
                if (last.speaker.equals(first.speaker) && last.time < first.time && first.time - last.time <= SEPARATE_POST_MS) {
                    tail.add(last);
                }
            }
        }
        // Android can include the last historic row again as the first new row.
        for (Turn h : historic) {
            if (!h.equals(current.get(0))) append(tail, h, posted, suppliedWindow);
        }
        for (int i = 0; i < current.size(); i++) {
            long window = i == 0 && !historic.isEmpty() && current.get(i).usable(posted, MAX_GAP_MS) ? suppliedWindow : MAX_GAP_MS;
            result.add(append(tail, current.get(i), posted, window));
        }
        tail.removeIf(turn -> !turn.usable(posted, MAX_GAP_MS));
        if (!key.isEmpty() && !conversation.isEmpty() && !tail.isEmpty()) {
            if (recent.size() >= MAX_THREADS) recent.remove(recent.keySet().iterator().next());
            recent.put(key, new Snapshot(conversation, posted, List.copyOf(tail), identified));
        }
        return result;
    }

    private static List<Turn> append(ArrayList<Turn> tail, Turn turn, long posted, long window) {
        if (!turn.usable(posted, window)) {
            tail.clear();
            return List.of();
        }
        if (!tail.isEmpty()) {
            Turn previous = tail.get(tail.size() - 1);
            if (!previous.speaker.equals(turn.speaker) || previous.time >= turn.time
                    || turn.time - previous.time > window) tail.clear();
        }
        tail.removeIf(t -> turn.time - t.time > window);
        if (tail.size() == MAX_TURNS) tail.remove(0);
        List<Turn> prior = List.copyOf(tail);
        tail.add(turn);
        return prior;
    }
}
