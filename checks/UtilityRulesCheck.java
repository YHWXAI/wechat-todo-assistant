package com.wechattodo.assistant;
import java.time.*;
import java.util.*;
public class UtilityRulesCheck {
    static int n,errors;
    static void eq(Object a,Object b){n++;if(!Objects.equals(a,b)){errors++;System.out.println("got "+a+" expected "+b);}}
    static final ZoneId z=ZoneId.of("Asia/Shanghai");
    static long t(String s){return LocalDateTime.parse(s).atZone(z).toInstant().toEpochMilli();}
    public static void main(String[] args){
        for(String[] row:new String[][]{
            {"【菜鸟】凭1-23-456到阳光小区西门取","1-23-456","阳光小区西门"},
            {"【丰巢】006321为您的取件码，地址：幸福路2号柜","006321","幸福路2号柜"},
            {"【菜鸟驿站】您的包裹已到星河小区北门驿站，请凭3-2-105取件","3-2-105","星河小区北门驿站"},
            {"【丰巢】快件已存入花园路8号丰巢柜，取件码：009832","009832","花园路8号丰巢柜"},
            {"快递已送达，请凭【A-320】到南门便利店领取","A-320","南门便利店"},
            {"包裹已到，取件码 7－5－09，取件地址：东区3栋一楼，电话123","7-5-09","东区3栋一楼"},
            {"【中通快递】请到红星小区二期西门取件，取件码为0021","0021","红星小区二期西门"},
            {"取件码：1234，地址：东门菜鸟驿站","1234","东门菜鸟驿站"},
            {"您的快递于12月5日15:28送达海棠路驿站，请凭6-8-90领取","6-8-90","海棠路驿站"},
            {"包裹已放在春风超市，凭码B001取件","B001","春风超市"},
            {"【菜鸟】凭2-3-91至金桥店取包裹","2-3-91","金桥店"},
            {"【快递】取件码123456，请于明天18:00前领取","123456",""},
            {"【丰巢】您的快件已入柜，取件码【005991】","005991",""},
            {"【菜鸟】取件码8-2-123，包裹已到达西门驿站","8-2-123","西门驿站"}
        }){eq(UtilityRules.codes(row[0]),Set.of(row[1]));eq(UtilityRules.address(row[0]),row[2]);}
        for(String s:new String[]{"登录验证码1234","取餐码1234","快递已取走，取件码1234","取件码已失效1234","快递请凭手机号领取","银行凭1234办理","快递取件码13800000000","取件码1234，验证码1234","您的包裹正在派送"})eq(UtilityRules.codes(s),Set.of());
        eq(UtilityRules.codes("快递取件码001，取件码002"),Set.of("001","002"));
        long now=t("2026-12-06T16:00");
        eq(UtilityRules.arrival("包裹于12月5日15:28送达",now,z),t("2026-12-05T15:28"));
        eq(UtilityRules.arrival("到达时间：2026-12-06 13:09",now,z),t("2026-12-06T13:09"));
        eq(UtilityRules.arrival("昨天下午3点20分已入库",now,z),t("2026-12-05T15:20"));
        eq(UtilityRules.arrival("请于18:00之前取件",now,z),null);
        eq(UtilityRules.arrival("到达时间：12月6日 09:13，请在20:00前领取",now,z),t("2026-12-06T09:13"));
        eq(UtilityRules.arrival("12:05已到阳光驿站",now,z),t("2026-12-06T12:05"));
        eq(UtilityRules.arrival("营业时间09:00-20:00",now,z),null);
        eq(UtilityRules.next(now,z,LocalTime.of(16,0),127),t("2026-12-07T16:00"));
        eq(UtilityRules.next(now,z,LocalTime.of(17,0),127),t("2026-12-06T17:00"));
        eq(UtilityRules.next(now,z,LocalTime.NOON,64),t("2026-12-13T12:00"));
        eq(UtilityRules.next(now,z,LocalTime.NOON,31),t("2026-12-07T12:00"));
        System.out.println(n+" checks, "+errors+" errors");if(errors>0)throw new AssertionError();
    }
}
