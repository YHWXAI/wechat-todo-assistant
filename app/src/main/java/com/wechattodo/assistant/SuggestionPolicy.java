package com.wechattodo.assistant;

import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.function.Function;

/** Only an explicit action clock can bypass user confirmation. */
final class SuggestionPolicy {
    enum Mode { AUTO, OFFER, SKIP }
    record Plan(Mode mode, long due, String slot) {}
    static final Plan SKIP = new Plan(Mode.SKIP, 0, "");
    enum Slot {
        EARLY("早上",7), MORNING("上午",9), NOON("中午",12), AFTERNOON("下午",15),
        HOME("下班",18), NIGHT("晚上",19), DAY("只说日期",9),
        WEEKEND("周末",9), WEEK("下周",9), PREP("提前一天准备",17);
        // Hidden contexts still have independent defaults and learning histories.
        static final java.util.List<Slot> COMMON = java.util.List.of(EARLY, NOON, AFTERNOON, HOME, NIGHT);
        final String label;
        final int hour;
        Slot(String label,int hour){this.label=label;this.hour=hour;}
        LocalTime initial(){return LocalTime.of(hour,0);}
    }

    // Only shorten a simple request. Preserve conditions, deadlines and multi-action wording.
    static String title(String body) {
        String text=body.strip().replaceFirst("[。！!]+$", "");
        if(text.matches("(?s).*(如果|要是|假如|之前|以前|提前|[，,。；;？?]).*")) return body;
        String action=text.replaceFirst("^(?:今天|明天|后天|明早|明晚|今晚|下周[一二三四五六日天]?|周末|周[一二三四五六日天])?", "")
                .replaceFirst("^(?:下班了?|早上|上午|中午|下午|晚上|傍晚)(?:回来|以后|之后)?", "")
                .replaceFirst("^(?:请你|麻烦你|记得|顺便|顺路|帮我|你)+", "")
                .replaceFirst("^去(?=买|拿|取|寄|送)", "");
        return action.matches("(?:买|拿|取|寄|送|带|整理|核对|联系|量|洗|确认|提交|打印|领取|检查|准备|预约|归还|缴纳).{2,48}") ? action : body;
    }

    static boolean wholeRequest(String s) {
        if (s.matches(".*(?:我自己|我来|我要|我去|他来|她来|不用|取消|不必|知会|抄送|例如|举例|话术|已经|还是|[?？@]|让.{1,6}去|由.{1,8}负责).*")) return false;
        return s.matches("^(?:明天|后天|今天)?下班.{0,6}(?:顺便|顺路|记得|帮我)(?:去)?(?:买|拿|带|取|寄|送|接).+")
                || s.matches("^(?:如果|要是|假如)(?:明天|后天|今天)(?:不?下雨|天气好|天晴|下雪|雨停了)[,， ]*(?:你|我们|咱们)?[^,，]{0,12}(?:去|来|记得|帮我).+")
                || s.matches("^(?:明天|后天).{0,14}要用[,， ]+(?:你|请|麻烦|记得|帮我)*提前(?:把|将)?.{1,40}(?:打印|备好|准备|整理|发我|带上|复印).{0,6}")
                || s.matches("^(?:上次|之前|刚才)说的[^,，]{2,18}[,， ]+(?:明天|后天|今天|下周|周).{0,12}(?:发我|发给我|交给我|带给我)[啊哈哦。!]*");
    }

    static Plan decide(String body, TaskRules.Match match, ZonedDateTime ref, long now, Function<Slot,LocalTime> times) {
        String s=body.replace("星期","周").replace("礼拜","周");
        String timing=match.trailingTime().isBlank()?match.clause():match.trailingTime();
        boolean conditional=s.matches(".*(?:如果|要是|假如|视情况|看天气).*");
        boolean prep=s.matches("^(明天|后天).{0,14}要用.*提前.*");
        if (s.matches(".*(?:上一条你来办|那件事你负责|的事情还是你负责|再(?:弄|做|处理|办)(?:吧|哈)?[。!！ ]*$|只知会你|仅供参考|打卡提醒).*")
                || s.matches(".*(?:现在|马上|立刻).{0,16}(?:发我|打印|给我|拿来).{0,15}(?:明天|后天).*用.*")) return SKIP;
        Long parsed=match.dueAt(ref);
        if (s.contains("周末") && TaskRules.precise(timing)) {
            LocalDate saturday=ref.toLocalDate().with(DayOfWeek.MONDAY).plusDays(s.contains("下周末")?12:5);
            if(parsed==null)return SKIP;
            LocalTime clock=Instant.ofEpochMilli(parsed).atZone(ref.getZone()).toLocalTime();
            long at=saturday.atTime(clock).atZone(ref.getZone()).toInstant().toEpochMilli();
            if(at<=now)at=saturday.plusDays(1).atTime(clock).atZone(ref.getZone()).toInstant().toEpochMilli();
            return at>now?new Plan(Mode.OFFER,at,""):SKIP;
        }
        if (!prep && TaskRules.precise(timing)) {
            if (parsed==null || parsed<=now) return SKIP;
            if (!conditional) return new Plan(Mode.AUTO,parsed,"");
            long at=parsed-30*60000L;
            if (at<=now) at=parsed;
            return new Plan(Mode.OFFER,at,"");
        }
        if (!TaskRules.hasSchedule(s) && !s.contains("下班") && !s.contains("周末")) s += " " + timing;
        LocalDate day=ref.toLocalDate();
        Slot slot=Slot.DAY;
        boolean weekend=s.contains("周末");
        if (prep) {
            if(s.startsWith("后天")) day=day.plusDays(1);
            slot=Slot.PREP;
        } else {
            if (weekend) {
                day=day.with(DayOfWeek.MONDAY).plusDays(s.contains("下周末")?12:5);
                if(day.isBefore(ref.toLocalDate())) day=day.plusDays(1);
                slot=Slot.WEEKEND;
            } else if (s.matches(".*下周(?![一二三四五六日天1-7]).*")) {
                day=day.with(TemporalAdjusters.next(DayOfWeek.MONDAY)); slot=Slot.WEEK;
            } else if (parsed!=null) day=Instant.ofEpochMilli(parsed).atZone(ref.getZone()).toLocalDate();
            else if(s.contains("后天")) day=day.plusDays(2);
            else if(s.matches(".*明[天早晚].*")) day=day.plusDays(1);
            else if(!s.matches(".*(?:今天|今晚|早上|上午|中午|下午|傍晚|晚上|下班).*")) return SKIP;
            if(s.matches(".*(?:下班|晚上回来|回家前).*")) slot=Slot.HOME;
            else if(s.matches(".*(?:早上|明早|一早|早晨).*")) slot=Slot.EARLY;
            else if(s.contains("上午")) slot=Slot.MORNING;
            else if(s.contains("中午")) slot=Slot.NOON;
            else if(s.contains("下午")) slot=Slot.AFTERNOON;
            else if(s.matches(".*(?:晚上|明晚|今晚|傍晚).*")) slot=Slot.NIGHT;
        }
        ZonedDateTime at=day.atTime(times.apply(slot)).atZone(ref.getZone());
        if(at.toInstant().toEpochMilli()<=now && weekend && day.getDayOfWeek()==DayOfWeek.SATURDAY) at=at.plusDays(1);
        if(at.toInstant().toEpochMilli()<=now && prep && day.equals(Instant.ofEpochMilli(now).atZone(ref.getZone()).toLocalDate()))
            at=Instant.ofEpochMilli(now).atZone(ref.getZone()).plusMinutes(30).withSecond(0).withNano(0);
        long due=at.toInstant().toEpochMilli();
        return due>now && (!prep || at.toLocalDate().equals(day)) ? new Plan(Mode.OFFER,due,slot.name()) : SKIP;
    }
}
