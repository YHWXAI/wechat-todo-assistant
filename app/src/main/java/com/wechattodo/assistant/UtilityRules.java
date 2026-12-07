package com.wechattodo.assistant;

import java.time.*;
import java.util.*;
import java.util.regex.*;

final class UtilityRules {
    static long next(long now,ZoneId zone,LocalTime time,int days){
        if((days&127)==0)throw new IllegalArgumentException("请选择重复日期");
        LocalDate date=Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
        for(int i=0;i<=7;i++,date=date.plusDays(1)){
            if((days & (1<<(date.getDayOfWeek().getValue()-1)))==0)continue;
            long at=date.atTime(time).atZone(zone).toInstant().toEpochMilli();
            if(at>now)return at;
        }
        throw new IllegalStateException();
    }
    private static final Pattern CODE=Pattern.compile("(?:取件密码|取件码|取件编号|取件口令|提取码|提货码|取货码|取快递码|凭码|凭)[\\s为是码\\[\\]:：【《「（(]*([A-Za-z0-9]{1,12}(?:[-－][A-Za-z0-9]{1,12}){0,3})(?![A-Za-z0-9－-])");
    private static final Pattern REVERSE=Pattern.compile("(?<![A-Za-z0-9-])([A-Za-z0-9-]{3,16})(?:】|\\])?(?:为您的|是您的|是你的|为本次)取件码");
    private static final Pattern SKIP=Pattern.compile("验证码|动态密码|登录码|已取件|已领取|取件成功|已取走|本人已签收|已失效|已过期|已被领取|取货成功|已出库|取件码失效|已被取出|取件完成|勿取|取餐");
    static Set<String> codes(String text){
        Set<String> out=new LinkedHashSet<>();
        text=REVERSE.matcher(text).replaceAll("取件码$1");
        if(SKIP.matcher(text).find()||!text.matches("(?s).*(快递|包裹|驿站|丰巢|菜鸟|快件|快递柜|取件码).*"))return out;
        Matcher m=CODE.matcher(text);
        while(m.find()){
            String code=m.group(1).replace('－','-');
            if(code.length()>=3 && code.matches(".*[0-9].*")&&!code.matches("1[3-9][0-9]{9}"))out.add(code);
        }
        return out;
    }
    private static final Pattern[] LOCATIONS={
        Pattern.compile("(?:取件地址|取货地址|取件地点|取件位置|自提点|地址|地点)[：:\\s为是]*([^，,。；;！!\\n]+)"),
        Pattern.compile("(?:前往|到|至|去|在)([^，,。；;！!\\n]{2,65}?)(?:领取|自提|取件|取货|取回|拿取|取快递|取包裹|取(?=[，。！!]|$))"),
        Pattern.compile("(?:已送达|送达|已到达|到达|已到店|已到|已存放至|已放置在|已放置于|已入库到|已投至|已送到|已抵达|已放在|已放入|已存入|已存放在|已投放至|已入库至|已送至|已投递至|已放至|已放|已至)[：:\\s]*([^，,。；;！!\\n]+)"),
        Pattern.compile("(?:^|】|[，,。；;\\s])([^，,。；;【】\\n]{0,40}(?:驿站|快递柜|代收点|服务站|快递超市|丰巢柜))(?=[，,。；;！!\\s]|$)")
    };
    static String address(String body){
        for(Pattern p:LOCATIONS){
            Matcher m=p.matcher(body);
            while(m.find()){
                String a=m.group(1).split("(?:取件码|提货码|取货码|取件密码|请凭|请及时|请尽快|联系电话|电话|营业时间|凭码|凭[0-9]|\\s请|https?://|【)",2)[0].trim()
                    .replaceFirst("^(?:达|了|您的|达至|位于|：|:)","").replaceFirst("(?:等待领取|领取|自提|取件|取货|取回|取|的包裹|】)$","").trim();
                if(a.length()>=2 && a.length()<=70 && !a.matches(".*(尽快|及时|请于|截止|之前|小时内|取件时间|派送中|取货时间|已到|已送|^时间|^达时间|^站$|^店$|^柜$|^货$|^\\d+[:：]\\d+).*"))return a;
            }
        }
        return "";
    }
    // Only use a clock explicitly associated with arrival. A pickup deadline is not arrival.
    private static final Pattern ARRIVAL=Pattern.compile("(?:到达时间|到件时间|入库时间|送达时间|到站时间|签收时间|于)?[：:\\s]*((?:\\d{4}[-年/])?\\d{1,2}[-月/]\\d{1,2}日?|今天|昨天)?\\s*(凌晨|早上|上午|中午|下午|晚上)?(\\d{1,2})[:：点时]([0-5]\\d)分?");
    static Long arrival(String body,long received,ZoneId zone){
        ZonedDateTime ref=Instant.ofEpochMilli(received).atZone(zone);
        Matcher m=ARRIVAL.matcher(body);
        while(m.find()){
            String after=body.substring(m.end());
            if(!m.group().matches("^(到达|到件|入库|送达|到站|签收)时间.*")
                && !after.matches("(?s)^\\s*(?:已|成功)?(?:到达|送达|入库|到站|存入|放入|送至|投递至|到件|放在|抵达|到店|放至|存放|已到|到(?=.{1,25}(?:驿站|快递柜|超市))).*"))continue;
            try{
                LocalDate d=ref.toLocalDate();
                String date=m.group(1);
                if("昨天".equals(date))d=d.minusDays(1);
                else if(date!=null&&!"今天".equals(date)){
                    String[] parts=date.split("\\D+");
                    int n=parts.length;
                    d=LocalDate.of(n==3?Integer.parseInt(parts[0]):d.getYear(),Integer.parseInt(parts[n-2]),Integer.parseInt(parts[n-1]));
                    if(n==2&&d.isAfter(ref.toLocalDate()))d=d.minusYears(1);
                }
                int h=Integer.parseInt(m.group(3));
                if(Arrays.asList("下午","晚上","中午").contains(m.group(2))&&h<12)h+=12;
                if("凌晨".equals(m.group(2))&&h==12)h=0;
                ZonedDateTime t=d.atTime(h,Integer.parseInt(m.group(4))).atZone(zone);
                if(date==null&&t.isAfter(ref)&&ref.getHour()<6&&h>=18)t=t.minusDays(1);
                if(!t.isAfter(ref.plusMinutes(5)))return t.toInstant().toEpochMilli();
            }catch(DateTimeException ignored){}
        }
        return null;
    }
}
