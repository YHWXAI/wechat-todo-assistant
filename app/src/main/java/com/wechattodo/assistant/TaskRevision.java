package com.wechattodo.assistant;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Interpret a closed change instruction. A partial title is never a withdrawal key. */
final class TaskRevision {
    static final String MATCH = "revision_thread=? AND revision_body=? AND revision_time BETWEEN ? AND ?";
    static final String EXACT_MATCH = "revision_thread=? AND revision_body=?";
    static final String ACTIVE = "_id=? AND done=0 AND withdrawn=0 AND original_body IS NULL";

    // Split only an independently introduced follow-up. Leave exceptions and qualifications intact.
    private static final Pattern NEXT_JOB = Pattern.compile("[。！!；;]\\s*(?=另外(?:请|麻烦|你)|另有一件事)");
    static int nextJob(MonitoringRules.Channel channel, String body) {
        Matcher split = NEXT_JOB.matcher(body);
        while (split.find()) {
            if (isChangeCommand(channel,body.substring(0,split.start()))) return split.end();
        }
        return -1;
    }

    record Target(String text, long originalTime) {}
    private static final Pattern ADDRESS = Pattern.compile("^@([^@\\s，,。:：]{1,50})[\\s，,:：]+");
    private static final String PREVIOUS = "(?:刚才那(?:条|项|件事)|刚发的那条|上一(?:条|项)|上条|前面那(?:件事|项))";
    private static final String PERSON = "(?:我自己|我|(?:老|小)[\\p{IsHan}]{1,3}|@[\\p{L}0-9_-]{1,30})";
    private static final String CHANGE = "(?:取消(?:了)?|撤回|作废(?:了)?|不用(?:你)?(?:办|做|跑|去)了|"
            + "(?:改(?:由|让)|换成|改派给)" + PERSON + "\\s*(?:负责|接手|来办|来做|处理)?)";
    private static final Pattern EXACT = Pattern.compile("^[「“]([^「」“”\\n]{4,1000})[」”][，,\\s]*(?:这(?:条|项|件事))?" + CHANGE + "[。！!.]?$");
    private static final Pattern ADJACENT = Pattern.compile("^(?:算了[，,\\s]*)?" + PREVIOUS + "[，,\\s]*" + CHANGE + "[。！!.]?$");
    private static final Pattern STATUS_QUESTION = Pattern.compile("^(?:「[^「」]{1,1000}」|“[^“”]{1,1000}”|"
            + PREVIOUS + ")[，, ]*(?:确定|确认|到底|真的|是)?(?:要|已经|是)?(?:取消|作废|撤回)(?:了)?(?:吗|么|嘛|没)[？?。]?(?:我(?:就)?问一下[。]?)?$");
    static boolean statusQuestion(MonitoringRules.Channel channel, String body) {
        return STATUS_QUESTION.matcher(unaddress(channel, body)).matches();
    }

    private static final Pattern OWNER_AT = Pattern.compile("(?:改派给|换成|改由|改让)@?([^\\s，,。！!]+?)(?:\\s*(?:负责|接手|处理|来做|来办))?[。！!.]?$");
    private static final String REF = "(?:群里前头说的那个|上(?:一条|一项|面那条|面那件|条)|前(?:一条|面那项)|刚(?:才|刚)(?:说的|那项|那条|那个活|那件事)|那(?:件事|项|个活)|这(?:一项|一单|件事|个活)|另一(?:件|项)|以前说的那件)(?:的事|那件事|说的那件)?";
    private static final Pattern POINTER = Pattern.compile("^(?:(?:补个名字|漏写经办人了|刚才忘了点你|麻烦|辛苦|请|那就|还是|至于)|[，,\\s])*"
            + "(?:(?:" + REF + ")[，,\\s]*(?:(?:就|是|麻烦|请|还是|由|让|换|交给|直接|算|归|得|要|给|改由|改派给|拜托|这次|就请|来|你|您|我|负责|接手|跟进|处理|办|做|安排|接|一下|了|吧|哈|啦|哦|的|下|就行)|\\s)+"
            + "|(?:请|麻烦)?你(?:来)?(?:负责|跟进|处理|接手|办)(?:一下)?" + REF + ")[。！!，,\\s]*$");
    private static final Pattern EXPLICIT_OWNER = Pattern.compile("@([^@\\s，,。:：]{1,50})(?=\\s|$)");
    private static final Pattern FILLER = Pattern.compile("(?:跟别人没关系|其他人抄收|具体.{0,8}(?:再说|再发|晚点说)|细节晚点发|等有空再说|弄完跟我说声|辛苦了|谢谢|麻烦了)[。！! ]*");

    static String unaddress(MonitoringRules.Channel channel, String text) {
        Matcher m = ADDRESS.matcher(text.strip());
        return m.find() && channel.recipients().isOwnName(m.group(1)) ? text.strip().substring(m.end()).strip() : text.strip();
    }

    static boolean pointer(MonitoringRules.Channel channel, String text) {
        String body = unaddress(channel,text);
        if (body.length() > 180) return false;
        Matcher mention = EXPLICIT_OWNER.matcher(body);
        StringBuffer addressed = new StringBuffer();
        while (mention.find()) {
            String replacement = channel.recipients().isOwnName(mention.group(1)) ? "你" : mention.group();
            mention.appendReplacement(addressed, Matcher.quoteReplacement(replacement));
        }
        body = mention.appendTail(addressed).toString();
        boolean ref = false;
        for (String part : body.split("[。；;！!，,]")) {
            part = part.strip();
            if (part.isEmpty() || FILLER.matcher(part).matches()
                    || part.matches("补个名字|漏写经办人了|我补一下分工")) continue;
            if (!POINTER.matcher(part).matches()) return false;
            ref = true;
        }
        return ref;
    }

    static boolean isChangeCommand(MonitoringRules.Channel channel, String body) {
        String command = unaddress(channel, body);
        return EXACT.matcher(command).matches() || ADJACENT.matcher(command).matches();
    }

    static Target target(MonitoringRules.Channel channel, String body, List<NotificationHistory.Turn> prior, long at) {
        String command = unaddress(channel,body);
        if (channel.kind() == RecipientRules.Context.GROUP && command.equals(body.strip())) return null;
        Matcher quote = EXACT.matcher(command);
        boolean exact = quote.matches();
        if (exact && (command.charAt(0) == '「') != (command.charAt(quote.end(1)) == '」')) return null;
        if (!exact && !ADJACENT.matcher(command).matches()) return null;
        String directive = exact ? command.substring(quote.end(1)+1) : command;
        Matcher assigned = OWNER_AT.matcher(directive);
        if (assigned.find()) {
            String name = assigned.group(1);
            if (channel.kind() != RecipientRules.Context.GROUP && !name.equals("我") && !name.equals("我自己")) return null;
            if (channel.recipients().isOwnName(name) || name.matches("所有人|全体成员")
                    || name.matches(".*(?:负责|接手|处理|来做|来办)$")) return null;
        }
        if (exact) return new Target(unaddress(channel,quote.group(1)),0);
        if (prior.isEmpty()) return null;
        var last=prior.get(prior.size()-1);
        if (last.time()<=0 || at<=last.time() || at-last.time()>30000L) return null;
        return new Target(unaddress(channel,last.body()),last.time());
    }
}
