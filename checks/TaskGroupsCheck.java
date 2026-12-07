package com.wechattodo.assistant;

import java.time.*;

public final class TaskGroupsCheck {
    private static final ZoneId ZONE=ZoneId.of("Asia/Shanghai");
    private static long at(String value){return LocalDateTime.parse(value).atZone(ZONE).toInstant().toEpochMilli();}
    private static void expect(String expected,String actual){
        if(!expected.equals(actual))throw new AssertionError(expected+" != "+actual);
    }
    public static void main(String[] args){
        long now=at("2026-12-30T23:58");
        expect("已逾期",TaskGroups.group(now-1,now,ZONE));
        expect("已逾期",TaskGroups.group(now,now,ZONE));
        expect("今天",TaskGroups.group(now+1,now,ZONE));
        expect("明天",TaskGroups.group(at("2026-12-31T00:01"),now,ZONE));
        expect("今天",TaskGroups.group(at("2026-12-31T00:01"),at("2026-12-31T00:00"),ZONE));
        expect("2027年1月1日",TaskGroups.group(at("2027-01-01T00:00"),now,ZONE));
        expect("12月30日",TaskGroups.group(now,at("2026-12-01T00:00"),ZONE));
        expect("未设时间",TaskGroups.group(null,now,ZONE));
        expect("07:05",TaskGroups.clock(at("2026-12-31T07:05"),ZONE));
        expect("已逾期  2 项",TaskGroups.heading(TaskGroups.LATE,2));
        expect("今天  4 项",TaskGroups.heading("今天",4));
        if(TaskGroups.overdue(false,null,now))throw new AssertionError("undated");
        if(TaskGroups.overdue(true,now-1,now))throw new AssertionError("completed");
        if(TaskGroups.overdue(false,now,now-1))throw new AssertionError("before deadline");
        if(!TaskGroups.overdue(false,now,now))throw new AssertionError("at deadline");
        if(!TaskGroups.overdue(false,now,now+1))throw new AssertionError("after deadline");
        if(TaskGroups.overdue(false,now+3600000,now+1))throw new AssertionError("postponed");
        System.out.println("17 date group checks passed");
    }
}
