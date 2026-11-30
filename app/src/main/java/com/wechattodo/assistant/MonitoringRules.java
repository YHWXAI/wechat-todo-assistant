package com.wechattodo.assistant;

import java.text.Normalizer;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

final class MonitoringRules {
    enum App {
        WECHAT("微信", "com.tencent.mm"), WECOM("企业微信", "com.tencent.wework"),
        QQ("QQ", "com.tencent.mobileqq"), TIM("TIM", "com.tencent.tim"),
        DINGTALK("钉钉", "com.alibaba.android.rimet"),
        FEISHU("飞书", "com.ss.android.lark"), TELEGRAM("Telegram", "org.telegram.messenger"),
        WHATSAPP("WhatsApp", "com.whatsapp");

        final String label;
        final String packageName;

        App(String label, String packageName) {
            this.label = label;
            this.packageName = packageName;
        }

        static App fromPackage(String packageName) {
            for (App app : values()) if (app.packageName.equals(packageName)) return app;
            return null;
        }
    }

    record Conversation(String title, boolean group, Set<String> aliases, boolean sharedAlias) {
        Conversation {
            title = normalize(title);
            aliases = Set.copyOf(aliases);
        }
    }

    record Channel(String title, RecipientRules.Context kind, RecipientRules recipients) {
        RecipientRules.Decision route(String body) {
            return recipients.evaluate(body, kind);
        }

        List<RecipientRules.Decision> routes(String body) {
            return recipients.evaluateAll(body, kind);
        }
    }

    private static final Pattern EXAMPLE_INTRO = Pattern.compile(
            "(?:下一(?:句|条)|接下来|下面|后面|我念一下|我读一下).{0,24}"
            + "(?:示例|样例|样本|举例|话术|模拟对话|示范台词|排练.{0,6}台词|我(?:自己|个人)的(?:计划|安排|行程))");
    private static final Pattern REAL_ASSIGNMENT = Pattern.compile(
            "(?:不是|并非|不再是)(?:一个|一段|什么)?(?:示例|样例|样本|举例|话术|模拟|示范|台词)|(?:真的|正式)(?:派给你|要你|交给你)");
    private static final Pattern NEW_ASSIGNMENT = Pattern.compile(
            "^(?:另(?:外|有一件)|还有(?:一件|件事)|回到正题|言归正传|说正事|这次真的|现在请你|现在麻烦你)");

    private static final Pattern UNRESOLVED_CHOICE = Pattern.compile(
            "(?:还没|尚未|忘了)(?:说|告诉|选定|决定|定|确定).{0,16}(?:哪|用|选|具体)"
            + "|(?:两种|两项|几种|几项|两套|两个方案).{0,25}(?:还没定|没确定|还在选|待定|还在比较)|(?:没敲定|忘.{0,4}(?:说|讲|告诉)).{0,18}(?:哪|做啥)");
    private static final Pattern BACK_REFERENCE = Pattern.compile(
            "(?:按|照)(?:刚才|刚刚|上面|上一条|之前|前面|那个意思)(?:说的)?(?:来|弄|办|做|走|执行)|(?:处理|弄好|搞定)(?:一下)?(?:那个|这个)"
            + "|(?:那个|这个|那件事).{0,8}(?:弄|处理|办好|办妥)|(?:落实|跟进)(?:一下)?那个");

    static boolean isNonTaskContinuation(String prior, String current) {
        String introduction = normalize(prior);
        String followup = normalize(current);
        if (NEW_ASSIGNMENT.matcher(followup).find()) return false;
        if (UNRESOLVED_CHOICE.matcher(introduction).find() && BACK_REFERENCE.matcher(followup).find()) {
            return true;
        }
        return EXAMPLE_INTRO.matcher(introduction).find()
                && !REAL_ASSIGNMENT.matcher(introduction).find();
    }

    private static final Pattern MEMBER_COUNT = Pattern.compile("\\s*\\([0-9]{1,5}\\)$");
    private static final RecipientRules UNCONFIGURED = new RecipientRules(Set.of(), Set.of());

    private MonitoringRules() {}

    // Copied plain text has no conversation title or verified group nickname.
    static RecipientRules.Decision clipboard(String body) {
        return UNCONFIGURED.evaluate(body, RecipientRules.Context.PRIVATE);
    }

    static String normalize(String value) {
        return value == null ? "" : Normalizer.normalize(value, Normalizer.Form.NFKC).replace('\u200b', ' ').strip();
    }

    static Channel notification(List<Conversation> configured, String conversation, String title, Boolean group) {
        String name = normalize(conversation);
        // Prefer the structured conversation name. The title can instead contain a sender or a summary.
        if (name.isEmpty()) name = normalize(title);
        return channel(configured, name, group);
    }

    static Channel visible(List<Conversation> configured, String title) {
        return channel(configured, normalize(title), null);
    }

    private static Channel channel(List<Conversation> configured, String name, Boolean group) {
        if (Boolean.FALSE.equals(group)) return new Channel(name, RecipientRules.Context.PRIVATE, UNCONFIGURED);

        String withoutCount = MEMBER_COUNT.matcher(name).replaceFirst("").strip();
        for (Conversation entry : configured) {
            if (entry.group() && (entry.title().equals(name) || entry.title().equals(withoutCount))) {
                Set<String> aliases = entry.aliases();
                RecipientRules recipients = aliases.isEmpty() ? UNCONFIGURED
                        : new RecipientRules(aliases, entry.sharedAlias() ? aliases : Set.of());
                return new Channel(entry.title(), RecipientRules.Context.GROUP, recipients);
            }
        }
        boolean groupChat = Boolean.TRUE.equals(group) || !withoutCount.equals(name);
        return new Channel(groupChat ? withoutCount : name,
                groupChat ? RecipientRules.Context.GROUP : RecipientRules.Context.PRIVATE, UNCONFIGURED);
    }
}
