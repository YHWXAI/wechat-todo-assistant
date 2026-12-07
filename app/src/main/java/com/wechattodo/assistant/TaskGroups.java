package com.wechattodo.assistant;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

final class TaskGroups {
    static final String LATE="已逾期";
    private static final DateTimeFormatter CLOCK=DateTimeFormatter.ofPattern("HH:mm",Locale.ROOT);
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("M月d日",Locale.CHINA);
    private static final DateTimeFormatter YEAR=DateTimeFormatter.ofPattern("yyyy年M月d日",Locale.CHINA);

    static boolean overdue(boolean done,Long due,long now) {
        return !done && due!=null && due<=now;
    }

    static String group(Long due,long now,ZoneId zone) {
        if(due==null)return "未设时间";
        if(overdue(false,due,now))return LATE;
        LocalDate today=Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
        LocalDate day=Instant.ofEpochMilli(due).atZone(zone).toLocalDate();
        if(day.equals(today))return "今天";
        if(day.equals(today.plusDays(1)))return "明天";
        return (day.getYear()==today.getYear()?DATE:YEAR).format(day);
    }

    static String clock(long due,ZoneId zone) {
        return CLOCK.format(Instant.ofEpochMilli(due).atZone(zone));
    }

    static String heading(String label,int count) {
        return label+"  "+count+" 项";
    }
}
