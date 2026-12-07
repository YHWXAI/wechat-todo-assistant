package com.wechattodo.assistant;

import java.util.regex.Pattern;

/** Analysis always works on a copy. Never feed the generated title back into the body. */
record ImportText(String body, String subject) {
    private static final Pattern PREFIX=Pattern.compile("^(?:今天|明天|后天|明早|明晚|下周[一二三四五六日天]?|周[一二三四五六日天]|下午|上午|早上|晚上|中午|今晚|[零一二三四五六七八九十两0-9]+点半?|[0-9]{1,2}[:：][0-9]{2}|之前|前(?=请|帮|记)|麻烦你?|请你?|记得|帮我|帮忙|别忘了|顺便|[，,\\s])+");
    private static String shortText(String s){
        return s.substring(0,s.offsetByCodePoints(0,Math.min(28,s.codePointCount(0,s.length()))));
    }
    String title(){
        String first=body.lines().map(String::strip).filter(x->!x.isEmpty()).findFirst().orElse("");
        String s=(subject==null||subject.isBlank()?first:subject.strip().lines().findFirst().orElse(""))
            .replaceFirst("^(?:#{1,6}\\s*|(?:主?标题|主题)\\s*[:：]\\s*)","").strip();
        if(subject!=null&&!subject.isBlank()&&!s.isEmpty())return shortText(s);
        var explicit=Pattern.compile("^[【《]([^】》]{2,28})[】》]").matcher(s);
        if(explicit.find())return explicit.group(1);
        if(has(body,"税号|纳税人识别号")&&has(body,"抬头|公司名称|开票"))return "公司开票信息";
        if(has(body,"收货人|收件人")&&body.contains("地址"))return "收货信息";
        if(has(s,"(?i)^(https?://|www\\.)"))return "保存的链接";
        String action=PREFIX.matcher(s).replaceFirst("").split("[，,。！？!?；;]",2)[0]
            .replaceFirst("一下(?=.{2,})","").replaceFirst("(谢谢|辛苦了|好吗|可以吗|吧|哦)$","").strip();
        return shortText(action.isEmpty()?first:action);
    }
    private static boolean has(String s,String regex){return Pattern.compile(regex).matcher(s).find();}
    static String category(String text,boolean task){
        if(!task&&has(text,"灵感|构思|创意|想法|试试|尝试|设计思路|新点子"))return "灵感";
        if(has(text,"报价|开票|税号|客户|供应商|项目|合同|会议|周报|包装设计|工作|样品|设计稿|发票|订单|办公|同事"))return "工作";
        if(has(text,"家里|收货|收件人|买菜|牛奶|药店|医院|物业|超市|洗车|旅行|购物|快递|家庭|取药|家人|房租|水电费"))return task?"日常":"生活";
        return task?"日常":"未分类";
    }
}
