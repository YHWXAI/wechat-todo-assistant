package com.wechattodo.assistant;

final class ReminderPolicy {
    enum Delivery { POSTED, BLOCKED, RETRY }

    // An explicit block ends this occurrence. A transient failure leaves it eligible for retry.
    static Delivery deliver(boolean enabled, Runnable send) {
        if (!enabled) return Delivery.BLOCKED;
        try {
            send.run();
            return Delivery.POSTED;
        } catch (RuntimeException failure) {
            return Delivery.RETRY;
        }
    }

    static boolean retry(long due,long now){
        return due>0 && due<=now && now-due<=15*60_000L;
    }

    static boolean offer(String text,long copied,long now){
        if(copied<=0 || copied>now || now-copied>10*60_000L)return false;
        String s=text.strip();
        if(s.isEmpty() || s.matches("[0-9 -]{4,40}"))return false;
        return !java.util.regex.Pattern.compile("验证码|动态口令|一次性密码|(?i:verification code|one.time password)|(?:密码|口令)\\s*[:：]").matcher(s).find();
    }
}
