package com.wechattodo.assistant;

import java.time.*;

public class RepeatRuleCheck {
    static int checks;
    static void expect(RepeatRule rule, String after, String expected) {
        ZoneId zone = ZoneId.of("Asia/Shanghai");
        long at = LocalDateTime.parse(after).atZone(zone).toInstant().toEpochMilli();
        long next = rule.next(at, zone, LocalTime.of(8, 0));
        String actual = next == 0 ? "-" : Instant.ofEpochMilli(next).atZone(zone).toLocalDateTime().toString();
        if (!expected.equals(actual)) throw new AssertionError(actual + " expected " + expected);
        checks++;
    }
    public static void main(String[] args) {
        LocalDate start = LocalDate.of(2026,12,7);
        RepeatRule daily = new RepeatRule(0,127,1,1,start,start.plusDays(1));
        if (!RepeatRule.read(127,daily.encode()).equals(daily)) throw new AssertionError();
        expect(daily,"2026-12-01T10:00","2026-12-07T08:00");
        expect(daily,"2026-12-07T08:00","2026-12-08T08:00");
        expect(daily,"2026-12-08T08:00","-");
        for(int mask=1;mask<=127;mask++) {
            for(int day=0;day<7;day++) {
                int offset=1;
                while ((mask & (1<<((day+offset)%7)))==0) offset++;
                expect(RepeatRule.read(mask,""),start.plusDays(day)+"T08:00",start.plusDays(day+offset)+"T08:00");
            }
        }
        RepeatRule monthly = new RepeatRule(2,127,1,31,start,null);
        expect(monthly,"2027-01-31T08:00","2027-02-28T08:00");
        expect(monthly,"2027-02-28T08:00","2027-03-31T08:00");
        expect(monthly,"2028-01-31T08:00","2028-02-29T08:00");
        expect(new RepeatRule(2,127,1,0,start,null),"2027-04-01T08:00","2027-04-30T08:00");
        RepeatRule yearly = new RepeatRule(3,127,2,29,start,null);
        expect(yearly,"2026-12-31T08:00","2027-02-28T08:00");
        expect(yearly,"2027-02-28T08:00","2028-02-29T08:00");
        System.out.println(checks+" recurrence checks and serialization passed");
    }
}
