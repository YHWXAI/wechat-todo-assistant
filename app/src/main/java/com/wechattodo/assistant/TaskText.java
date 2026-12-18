package com.wechattodo.assistant;

import java.util.regex.Pattern;

/** Derive a compact list label without changing the saved text. */
final class TaskText {
    private static final Pattern LEAD=Pattern.compile(
            "^(?:[，,：:、。\\s]+|请帮我|麻烦你?|请(?!假|款|示|教|客|购|求|柬|帖|愿|缨)你?|帮我|帮忙|记得|别忘了|提醒我|记一下|辛苦你|你好[，,]|早上好[，,]|(?:(?:日常|工作)?待办(?:事项)?|任务)[：:]|#{1,6}\\s+)");
    private static final Pattern PERIOD=Pattern.compile(
            "^(?:今天|明天|后天|下周[一二三四五六日天]?|周末|早上|上午|中午|下午(?!茶)|晚上|傍晚|凌晨)");
    private static final Pattern END=Pattern.compile("[。！？!?；;\\r\\n]|[，,]\\s*(?=谢谢|辛苦|地址[：:]|电话[：:]|联系人[：:])");
    private static final Pattern TRAILING=Pattern.compile("[，,。！!\\s]+$|(?:谢谢|辛苦了|好吗|可以吗|吧|哦)$");
    private static final int LIMIT=28;

    static String title(String body){
        String text=body.strip();
        if(text.isEmpty())return "图片待办";
        // Only inspect a short prefix even when a whole document was shared.
        String first=text.substring(0,Math.min(480,text.length()));
        String action=first;
        for(int i=0;i<16&&!action.isEmpty();i++){
            String next=LEAD.matcher(action).replaceFirst("");
            if(next.equals(action)){
                next=TaskRules.voiceAction(action);
                if(next.equals(action))next=PERIOD.matcher(action).replaceFirst("");
                if(!next.equals(action))next=next.replaceFirst("^(?:之前|以前|前(?=请|帮|记|把|将|交|发|完|提))","");
            }
            if(next.equals(action))break;
            action=next.stripLeading();
        }
        if(action.isBlank())action=first;
        if(action.matches("(?is)^(?:https?://|www\\.).*"))return "查看链接";
        String label=END.split(action,2)[0].strip();
        label=label.replaceFirst("^(核对|检查|整理|联系|确认|量|查|看|问|买|取|发|带)一下(?=.+)","$1");
        label=TRAILING.matcher(label).replaceFirst("").strip();
        if(label.isEmpty())label=first.lines().findFirst().orElse(first).strip();
        if(label.codePointCount(0,label.length())<=LIMIT)return label;
        return label.substring(0,label.offsetByCodePoints(0,LIMIT-1)).stripTrailing()+"…";
    }

    // Only independent legacy titles need their own line in the single editable field.
    static boolean hasSeparateTitle(String title,String body){
        if(title==null||title.isBlank())return false;
        String t=title.strip();
        if(body.isBlank())return !t.equals("图片待办");
        return !body.contains(t)&&!t.equals(title(body))&&!t.equals(new ImportText(body,null).title());
    }

    static String editable(String title,String body){
        if(!hasSeparateTitle(title,body))return body;
        return body.isBlank()?title:title+"\n"+body;
    }
}
