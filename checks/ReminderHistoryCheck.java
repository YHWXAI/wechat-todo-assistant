package com.wechattodo.assistant;

public class ReminderHistoryCheck {
    public static void main(String[] args) {
        String record = "1796561735830|倒计时|1796561735821|已提交通知|闹钟铃声";
        String raw = record + "\n    ";
        String first = ReminderHistory.recent(raw, 100);
        if (!record.equals(first)) throw new AssertionError("XML whitespace");
        String mixed = "1|旧|1|a|b\nxxx|a|4|b|c\n20|a|bad|b|c\n" + raw;
        if (!record.equals(ReminderHistory.recent(mixed, 10))) throw new AssertionError("invalid rows");
        if (!record.equals(ReminderHistory.recent(first, 10))) throw new AssertionError("reload");
        if (ReminderHistory.recent((record+"\n").repeat(210), 0).lines().count()!=200)
            throw new AssertionError("history limit");
    }
}
