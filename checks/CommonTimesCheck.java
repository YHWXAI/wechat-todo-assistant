package com.wechattodo.assistant;

import android.content.SharedPreferences;
import java.lang.reflect.Proxy;
import java.time.*;
import java.util.*;
import static com.wechattodo.assistant.SuggestionPolicy.Slot;

// In-memory preferences only. Exercise the production migration and learning code.
public final class CommonTimesCheck {
    private static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        Map<String,Object> data=new HashMap<>();
        var prefs=(SharedPreferences)Proxy.newProxyInstance(CommonTimesCheck.class.getClassLoader(),
                new Class<?>[]{SharedPreferences.class,SharedPreferences.Editor.class},(self,m,a)->{
            switch(m.getName()){
                case "contains": return data.containsKey(a[0]);
                case "edit": return self;
                case "apply": return null;
                case "remove": data.remove(a[0]);return self;
                case "putBoolean": case "putString": case "putInt": data.put((String)a[0],a[1]);return self;
                case "getBoolean": case "getInt": case "getString": return data.getOrDefault(a[0],a[1]);
                default: throw new UnsupportedOperationException(m.getName());
            }
        });
        check(Slot.COMMON.stream().map(s->s.label+s.initial()).toList().equals(
                List.of("早上07:00","中午12:00","下午15:00","下班18:00","晚上19:00")));
        data.put("unrelated",false);
        data.put("body:pending","test");
        for(Slot s:Slot.values()){
            data.put(s.name(),"11:11");data.put("last"+s,"13:20");data.put("count"+s,2);
        }
        Suggestions.resetLegacyTimes(prefs);
        check(data.size()==3 && Boolean.FALSE.equals(data.get("unrelated")) && "test".equals(data.get("body:pending")));
        var day=LocalDate.of(2026,12,5);
        long proposed=day.atTime(9,0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        long chosen=proposed+20*60000L;
        for(Slot s:List.of(Slot.EARLY,Slot.WEEKEND)){
            for(int i=0;i<2;i++){
                Suggestions.learn(prefs,s.name(),proposed,chosen);
                Suggestions.resetLegacyTimes(prefs);
                check(!data.containsKey(s.name()));
            }
            Suggestions.learn(prefs,s.name(),proposed,chosen);
            Suggestions.resetLegacyTimes(prefs);
            check("09:20".equals(data.get(s.name()))&&!data.containsKey("count"+s));
        }
        check(!data.containsKey("DAY"));
        check(!Suggestions.confirmed(prefs,Slot.EARLY));
        for(Slot slot:Slot.COMMON){
            check(!Suggestions.confirmed(prefs,slot));
            Suggestions.choose(prefs,slot,slot.initial());
            check(Suggestions.confirmed(prefs,slot));
            for(int i=0;i<4;i++)Suggestions.learn(prefs,slot.name(),proposed,chosen);
            check(Suggestions.time(prefs,slot).equals(slot.initial()));
            Suggestions.choose(prefs,slot,LocalTime.of(18,37));
            check(Suggestions.time(prefs,slot).equals(LocalTime.of(18,37)));
            Suggestions.choose(prefs,slot,null);
            check(!Suggestions.confirmed(prefs,slot) && Suggestions.time(prefs,slot).equals(slot.initial()));
        }
        System.out.println("PASS: five defaults, one-time reset, unrelated data preserved, independent learning, manual confirmation, edits and reset");
    }
}
