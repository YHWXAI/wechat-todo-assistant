package com.wechattodo.assistant;
public class ReminderPolicyCheck {
    public static void main(String[] args){
        int[] calls = {0};
        Runnable post = () -> calls[0]++;
        assert ReminderPolicy.deliver(false, post) == ReminderPolicy.Delivery.BLOCKED;
        assert calls[0] == 0;
        assert ReminderPolicy.deliver(true, () -> {throw new IllegalStateException();}) == ReminderPolicy.Delivery.RETRY;
        assert ReminderPolicy.deliver(true, post) == ReminderPolicy.Delivery.POSTED;
        assert calls[0] == 1;
        long now=2_000_000;
        assert ReminderPolicy.retry(now-900000,now);
        assert !ReminderPolicy.retry(now-900001,now);
        assert !ReminderPolicy.retry(now+1,now);
        assert !ReminderPolicy.retry(0,now);
        assert ReminderPolicy.offer("明天去取快递",now-600000,now);
        assert !ReminderPolicy.offer("旧消息",now-600001,now);
        for(String s:new String[]{"验证码 123456","密码：abc","123456","6222 1234 5678 9012","Verification code 1234"," "})
            assert !ReminderPolicy.offer(s,now,now):s;
    }
}
