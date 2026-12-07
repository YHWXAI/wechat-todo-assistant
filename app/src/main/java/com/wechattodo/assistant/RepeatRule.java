package com.wechattodo.assistant;

import java.time.*;

/** Calendar dates are inclusive. Day 0 means the last day of every month. */
record RepeatRule(int kind,int mask,int month,int day,LocalDate start,LocalDate end){
    static RepeatRule legacy(int mask){return new RepeatRule(mask==127?0:1,mask,1,1,LocalDate.of(1970,1,1),null);}
    String encode(){return kind+","+mask+","+month+","+day+","+start+","+(end==null?"":end);}
    static RepeatRule read(int mask,String encoded){
        if(!encoded.contains(","))return legacy(mask);
        String[] v=encoded.split(",",-1);
        return new RepeatRule(Integer.parseInt(v[0]),Integer.parseInt(v[1]),Integer.parseInt(v[2]),Integer.parseInt(v[3]),LocalDate.parse(v[4]),v[5].isEmpty()?null:LocalDate.parse(v[5]));
    }
    String label(){
        if(kind==0)return "每天";
        if(kind==2)return day==0?"每月最后一天":"每月 "+day+" 日";
        if(kind==3)return "每年 "+month+" 月 "+day+" 日";
        if(mask==31)return "周一至周五";
        if(mask==96)return "周末";
        StringBuilder b=new StringBuilder("每周");
        for(int i=0;i<7;i++)if((mask&(1<<i))!=0)b.append("一二三四五六日".charAt(i));
        return b.toString();
    }
    long next(long after,ZoneId zone,LocalTime time){
        LocalDate d=Instant.ofEpochMilli(after).atZone(zone).toLocalDate();
        if(d.isBefore(start))d=start;
        for(int i=0;i<10;i++){
            LocalDate candidate=d;
            if(kind>=2){
                YearMonth m=kind==3?YearMonth.of(d.getYear(),month):YearMonth.from(d);
                candidate=m.atDay(day==0?m.lengthOfMonth():Math.min(day,m.lengthOfMonth()));
            }
            if(end!=null&&candidate.isAfter(end))return 0;
            if(!candidate.isBefore(d)&&(kind!=1||(mask&(1<<(d.getDayOfWeek().getValue()-1)))!=0)){
                long at=candidate.atTime(time).atZone(zone).toInstant().toEpochMilli();
                if(at>after)return at;
            }
            d=switch(kind){case 2->d.withDayOfMonth(1).plusMonths(1);case 3->d.withDayOfYear(1).plusYears(1);default->d.plusDays(1);};
        }
        return 0;
    }
}
