package com.wechattodo.assistant;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import static com.wechattodo.assistant.NotificationFrameModel.Kind;

/** Resolve a turn against the visible speaker's preceding frame before classifying it in isolation. */
final class NotificationIntent {
    enum Outcome { STANDALONE, SKIP, CREATE }
    record Reading(Outcome outcome, String body, String timing, long reference, String reason) {}
    private enum Owner { UNKNOWN, SELF, OTHER }
    private record Frame(Kind kind, Owner owner, String context, long time) {}
    private final NotificationFrameModel model;

    private final AssignmentModel assignments;

    NotificationIntent(NotificationFrameModel model) { this(model, null); }

    NotificationIntent(NotificationFrameModel model, AssignmentModel assignments) {
        this.model = model;
        this.assignments = assignments;
    }

    private static final Pattern QUOTE = Pattern.compile("“[^”]*”|「[^」]*」|『[^』]*』|\"[^\"\\n]*\"|‘[^’]*’");
    private static final Pattern MENTION = Pattern.compile("@([^@\\s,，。;；:：!?！？、]{1,40})");
    private static final Pattern BREAK = Pattern.compile("[,，。;；!?！？\\n]+");
    private static final Pattern HANDOFF = Pattern.compile("负责|接手|接班|接替|交给|分给|轮到|归你|你来|来办|来做|换你|改由|改派|托给|拜托|托付|轮值|这趟.{0,5}你|安排给");
    private static final Pattern FYI = Pattern.compile("知会|知悉|抄送|过目|旁听|留底|你.{0,5}(?:不用|先走|休息|放假)|等.{0,3}结果|知道就|只管收|给你看");
    private static final Pattern RESET = Pattern.compile("另(?:外|有一件|一件事)|说(?:个)?正事|回到正题|言归正传|正式(?:请|交|安排)|真(?:要|得|有件事)|现实里|(?:练习|排练|演示|举例|试读|台词).{0,5}(?:结束|完了|到这里)|不是(?:示范|范本|举例|例子|演习|模拟)");
    private static final Pattern EDIT = Pattern.compile("(?:请|你|帮我|麻烦|记得).{0,24}(?:校对|润色|改写|翻译|剪辑|录制|打印|排版).{0,18}(?:稿|台词|例文|文案|样本|话术)|(?:稿|台词|例文|文案|样本|话术).{0,18}(?:校对|润色|翻译|改写|排版).{0,12}(?:发我|交我|传给)");
    private static final Pattern EXAMPLE = Pattern.compile("举(?:个|一个)?例|打个比方|照读|照念|角色扮演|台词(?:是|如下)|(?:这|下|后)一?(?:条|句|段).{0,12}(?:示例|样本|样稿|演示|例文|话术)|(?:只是|仅作|这是).{0,8}(?:素材|例句|示范|范文|稿子)|(?:这话|这句|这条).{0,14}(?:示例|范例|例句)|(?:模板|讲义|教材|脚本|范文).{0,5}(?:上|里|原句|写着)|我.{0,6}(?:来演|扮演|试读|演示给你)");
    private static final Pattern REFER = Pattern.compile("(?:按|照)(?:着)?(?:我|咱们)?(?:刚才|前面|上面|前边|刚说|原来|刚刚|上条|上一条)|(?:那件|上面那|那一项|那个|老样子|那份).{0,9}(?:办|弄|处理|跟|搞|落实)|(?:处理|弄|搞|落实|跟进|办)(?:一下|好|掉)?(?:上面说的|那个|那项|那件)|(?:那|到时).{0,12}(?:弄好|搞定|弄妥|办妥)|前面说的|照办");
    private static final Pattern UNSET = Pattern.compile("还(?:没|不)(?:有)?(?:决定|确定|清楚|知道|选定|挑|说|定)|没(?:想好|拿准|敲定|说清)|不知(?:道)?(?:具体|究竟|哪)|待定|未定|等.{0,6}另(?:说|通知)");
    private static final Pattern TOPIC = Pattern.compile("(?:要办的(?:那件)?事(?:情)?|说的(?:那件事)?|具体要求|唯一要做的|要做的|要你办的|待处理项)(?:就)?是[:：，, ]?(.{4,100})");
    private static final Pattern ACTION = Pattern.compile("把.{1,32}(?:搬|移|挪|递|摆|抬|推|送|拿|收|取|放|量|测|抄|寄|核|交|签|发|拍|贴|装|拆|传)|(?:寄|取|领|收|核对|核实|测量|丈量|清点|盘点|结清|搬|移到|挪|送|拍|登记|打印|补交|填写|签收|复印|联系|归还|查清|问清).{1,28}");
    private static final Pattern DELIVERY = Pattern.compile("回执|票据|尺寸|净[宽高]|宽度|长度|高度|间距|直径|读数|编号|押金|报数|拍.{0,12}发我|发我.{0,6}(?:照片|一份)|拍.{0,6}(?:标签|铭牌)|告诉我|测.{0,8}发我|量.{0,12}(?:数|宽|深|厚|长)");
    private static final Pattern MEASURE = Pattern.compile("(?:量|测).{1,24}(?:尺寸|净宽|净高|直径|长宽|宽度|高度|厚度|间距|长度)");
    private static final Pattern PHYSICAL = Pattern.compile("搬|移到|移开|挪|抬|推到|推回|垫|托住|扶|递|摆|举|按住|架到|放到|放进|挂上|靠到|拉住|撑|立起|往.{0,12}(?:推|搬|放|移|靠)|放在");
    private static final Pattern LATER = Pattern.compile("(?:大?后天|明[天早晚晨儿]|今[晚夜]|下(?:下)?周[一二三四五六日天末]?|(?:周|星期|礼拜)[一二三四五六日天末]|月底|下(?:班|回|次)|散场后|收工后|晚点|回头|忙完|闭店后|等.{1,10}(?:结束|到齐|到场)后)(?:(?:上午|早上|下午|晚上|中午|傍晚|午休|放学后|下班后))?(?:[零一二三四五六七八九十两0-9]{1,3}点(?:一刻|三刻|半|[零一二三四五六七八九十0-9]{1,3}分?)?|[0-9]{1,2}:[0-9]{2})?");
    private static final Pattern NOW = Pattern.compile("眼下|现在|马上|这会儿?|正(?:扶着|举着|拍着|撑着|站在)|就在.{0,4}(?:旁边|眼前|手边)|趁我|立刻|当场");
    private static final Pattern HOLD = Pattern.compile("(?:先|暂时|今天|现在).{0,4}(?:别(?:动|搬|挪|弄|拆|急)|不要动|放着|搁着|不动|留着|保持原样)");
    private static final Pattern USE = Pattern.compile("留(?:着|给|到)|为了|以便|拿来用|要用|要拿|用得上|备用|好用|才用|方便.{0,9}(?:用|拿)|拍照用");
    private static final Pattern REQUEST = Pattern.compile("麻烦|帮我|帮忙|替我|拜托|请(?!问)|记得|劳烦|辛苦|你.{0,6}(?:把|去|给|再|来|拿|收)|(?:^|[,，。 ])把");
    private static final Pattern DISQUALIFY = Pattern.compile("我(?:自己|打算|准备|来(?:搬|取|办)|明[天晚早].{0,3}(?:去|来))|(?:他|她)负责|据说|随口|要不要|如果|假如|也许|说不定|可能会|已(?:经|办妥)|不用再|不必再|取消|作废|(?:了没|过没|了吗|过吗)|怎么(?:量|测|办)|是不是|有没有人|自愿|不用你");
    private static final Pattern BRIDGE = Pattern.compile("^(?:(?:好|嗯)[,， ]*)?(?:听(?:着|好了)|往下看|我(?:接着|继续)说|具体(?:如下|是这样)|第一步(?:是)?|看(?:下面|下条)|我分开说)[。:：！! ]*$");

    private static final Pattern DOCUMENT = Pattern.compile("稿|文案|话术|台词|措辞|讲义|题目|例文|范文|说明|须知|通知正文|发言词");
    private static final Pattern REVISION = Pattern.compile("润色|校对|改写|翻译|精简|排版|校订|译成|改顺|改成.{0,8}(?:书面|口语|英文|一页)");
    private static final Pattern HAND_BACK = Pattern.compile("(?:发|传|交|回|给|寄)(?:给)?我|交稿|交一版|交定稿|定稿.{0,5}(?:传|发|交)|给.{1,7}(?:一版|定稿)");
    private static final Pattern DIMENSION = Pattern.compile("(?:量|测).{0,55}(?:多[长宽高深厚重]|长宽|尺寸|直径|宽度|厚度|深度|长度|高度|厘米数|毫米数)");
    private static final Pattern REQUEST_RESULT = Pattern.compile("麻烦|劳烦|劳驾|拜托|辛苦|帮(?:我|忙|个忙)|替我|请你|请.{0,10}(?:量|测|改|校)|记得|烦请");
    private static final Pattern NON_REQUEST = Pattern.compile("是不是|有没有|要不要|怎么(?:量|测|改)|怎么算|如何|已经|刚(?:刚)?(?:量|测|改)|不用|不必|免交|仅供|我来(?:量|测|弄|改)|自己(?:去|来)|原话|随口|举例|试读|测试.{0,6}(?:转写|转录|转文字)");
    private static final Pattern ALL_START = Pattern.compile("^@(?:所有人|全体成员|全体人员|全员|everyone|all)(?=$|[\\s，,。:：；;])", Pattern.CASE_INSENSITIVE);
    private static final Pattern EXEMPT = Pattern.compile("^(?:[\\s，,:：]*(?:你|这一批|这次|这回|先|本次|暂时|就|已经)){0,5}[\\s，,:：]*(?:免(?:交|填|报|签|传|登记)|除外|不(?:用|必|需要|参加|在内)|无须|无需|只(?:管|需)?(?:知悉|知会|看|听))");
    private static final Pattern INCLUDED = Pattern.compile("包括|包含|也(?:得|要|交|填|算|在内)|同样(?:得|要|需要)|也在.{0,4}(?:内|名单)");
    private static final Pattern OBLIGATION = Pattern.compile("请|记得|麻烦|要|务必|须|一律|分别|各自|每人");
    private static final Pattern SEPARATE = Pattern.compile("另(?:外|有|一项|一件)|不过|但是|同时.{0,10}(?:请|你要)|还有.{0,6}(?:项|件事)");
    private static final Pattern REPOSITION = Pattern.compile("搬|移到|挪|抬|推(?:到|进|回|远)|扶住|撑住|托住|稳住|摆(?:到|在|正)|往.{0,15}(?:推|移|靠)");
    private static final Pattern DEICTIC = Pattern.compile("这边|那边|旁边|靠.{0,6}(?:墙|窗|边)|门.{0,6}(?:口|边|后面|里)|一点|一下|架子上|里边|里面|脚边|那侧");
    private static final Pattern DEFER = Pattern.compile("改天|到时候|到时|约(?:好|定|在)|轮班|接班|再(?:来|去|帮|挪|搬|收|摆)|有空|得空|抽空|忙完|回头|顺路|回来后|开工|下次|收工|换班|先搁|先放着|先留");
    private static final Pattern TIME_SUFFIX = Pattern.compile("^(?:下班前|开门前|出门前|到场后|之前|之后|前|后|时)?[，,\\s]*");
    private static final Pattern MOTION_REQUEST = Pattern.compile("^(?:回去|回来|过去|过来|去|到).{0,16}?把");
    // A change of owner and a separate deliverable often share one notification.
    private static final Pattern SECOND_DUTY = Pattern.compile("^(?:(?:周|星期|礼拜)[一二三四五六日天]|明[早晚天]|下周[一二三四五六日天])?(?:改由你|你)(?:(?:周|星期|礼拜)[一二三四五六日天]|明[早晚天]|下周[一二三四五六日天])?把[^，,。；;！？?!]{2,80}$");
    private static final Pattern TRANSFER = Pattern.compile("(?:小|老)[\\p{IsHan}]{1,3}(?:不用去了|不用办了|办|接手|负责)$");
    private static final Pattern DIRECT_DUTY = Pattern.compile("^(?:(?:请|麻烦|辛苦)你(?:来)?负责|你来负责|由你负责)");
    private static final Pattern RESPONSIBLE = Pattern.compile("(?:交给|换成|改由|由|换|轮到|请|分给|托给|负责人(?:还是|是|为)|经办人(?:还是|是|为)|主办(?:还是|是|为))\\s*$");
    private static final Pattern FYI_ONLY = Pattern.compile("知会|知悉|抄送|过目|旁听|留.{0,2}底|同步.{0,4}(?:一下|消息)|只(?:抄收|看|听|等|收)|不用(?:管|做|办|来|跑)");

    private static final Pattern DIRECTED = Pattern.compile("你(?=后天|下周|明[天早晚]|今[天晚]|周[一二三四五六日])|(?:真要你做|你定个提醒)|你(?:来|到|去|负责|再来|再带)|请(?:在|把|你|周|明)|(?:帮|替|给)我|劳驾|麻烦|别忘|记得|把.{1,24}(?:带来|发我|交给|发给|送到)|今天先.{1,24}留在我这");
    private static final Pattern DELIVER = Pattern.compile("(?:接(?:一下)?(?:我|人|娃|外婆|爷爷|孩子|奶奶|外公)|接待|交给|给我一版|核一下|捎|带去|拿回|问问|查一下|问一下|顺手带|发我|打电话|领回|带回|交到|取回|拍给我|给我发|去.{1,12}(?:领|取)|送(?:到|去|给)|领(?:取|一下)|再来.{0,12}拿|寄(?:出|给))");
    private static final Pattern BLOCK_ASSIGNMENT = Pattern.compile("还是(?:我|你|他)|谁去|还没定|待定|可能|也许|假如|举例|示例|话术|照旧|不用你|我(?:自己|会|负责)|由(?:小|老)|(?:已经|有没有|要不要)|[？?]|取消|抄送|知会");
    private static final Pattern PRIVATE_DUTY = Pattern.compile("需要有人(.{3,70})[。.!！]?$");
    private static final Pattern CLOCK_BOUND = Pattern.compile("([零一二两三四五六七八九十0-9]{1,3}点(?:一刻|三刻|半|[零一二两三四五六七八九十0-9]+分?)?)(?:前)?我(?:要|得)(?:报数|用|交)");
    private static final Pattern SPLIT_OWN = Pattern.compile("[，,；;]\\s*(?=(?:小|老)[\\p{IsHan}]{1,3}(?:去|负责|来办|接手))");

    // A concrete time and an explicit request in the same clause establish ownership.
    // Parse the request before inspecting alternatives in its object ("确认是谁去取").
    private static final Pattern REQUEST_HEAD = Pattern.compile(
            "^(?:再(?:帮我|替我)|请(?:你|您)?(?:替我|帮我)?|麻烦(?:你|您)?|劳烦(?:你|您)?|替我|帮我|你(?:来)?负责|你(?:先|来)?(?:把|帮我|替我|给|去)|记得|先帮我|把)");
    private static final Pattern AT_PLACE = Pattern.compile("^(?:在|到)[^,。!?;@]{1,14}?(?=帮我|替我|麻烦|请|来接|接(?=[\\p{IsHan}])|拿走|取回)");
    private static final Pattern PICKUP = Pattern.compile("^(?:来)?接(?:一下)?(?:我|孩子|奶奶|外婆|爷爷|外公|小[\\p{IsHan}]{1,2})");
    private static final Pattern NAMED_WORKER = Pattern.compile("(?:的是|的(?:负责人|经办人)是|改由)((?:小|老)[\\p{IsHan}]{1,3})(?=[,，。;；！! ]|$)");
    private static final Pattern HANDLING = Pattern.compile(
            "接(?:我|一下|小[\\p{IsHan}])|关(?:了|好|掉|上)|改(?:了|好|成)|登记|填(?:写|一下)|收好|收拾|确认|查一下|核一下|回(?:个|一下)?电话|回个|联系|快递|寄|交|送|取|领|拍|拿|发|问|给|打印|放|装|带|量|锁|核对|清点|整理|写|抄|传|贴");
    private static final Pattern ASSIGNMENT_EXCLUSION = Pattern.compile(
            "示例|范例|比如|随便说|原计划|排练(?:用|台词|时说)|举例|话术|已经|暂时不|不用|还没定|待定|再决定|取消|作废|改由|听说|也许|假如|可能|的话|还没想好|有没有人|是不是应该");
    private static final Pattern EXAMPLE_LABEL = Pattern.compile(
            "(?:用作|用来做|当作|作为|是|属于).{0,15}(?:范本|示例|示范|台词|样例|范例|例句|回复模板|话术)");
    private static final Pattern OTHER_PART = Pattern.compile(
            "[，,；;]\\s*(?=(?:(?:剩下|其他|其余|别)的?我(?:自己|来)|(?:旧的|之前的)(?:说明|要求|安排)不用|(?:小|老)[\\p{IsHan}]{1,3}(?:去|负责|来办|接手)))");

    private static final Pattern DIRECT_PREFIX = Pattern.compile("^(?:拜托|劳烦|劳驾|请|麻烦|辛苦)?(?:你|您)(?=后天|明[天早晚]|今[晚天]|下周|周|星期)");
    // Background about the sender or logistics can precede a self-contained request.
    // Do not strip hypothetical, reported, sample or already assigned work.
    private static final Pattern PREFACE = Pattern.compile(
            "^(?:[^,。;!?]{0,16}(?:再聊|再讨论|再商量|再聊天|真麻烦你|时间发你|说定了|定下来|计划.{0,3}确认|晚点到|先盘点|要用|说正事|别忘了)[^,。;!?]{0,8})$");
    private static final Pattern SUBORDINATE = Pattern.compile("假设|要是|如果|听说|他说|她说|原话|举例|示例|以前|是否|要不要");
    private static final Pattern LOGISTIC_SUFFIX = Pattern.compile(
            "[，,](?:我留的.{0,9}(?:号码|名字|电话)|地点还是.{1,12}|别的我来|我手里还有.{1,8}|等我到了.{1,8}|我那会儿不在|方便吗[？?]|其他的我自己.{1,14})[。.!！?？]*$");

    private static final Pattern ON_SITE = Pattern.compile("^(?:快(?:点)?(?:把|帮|给)|现在(?:就)?(?:把|帮|给)|马上(?:把|帮|给))");
    private static final Pattern PURPOSE_TIME = Pattern.compile("^(?:这.{0,6})?(?:明[早晚天]|后天|下周.{0,2}).{0,6}(?:还|才|要|会)?用");
    private static final Pattern WORK_PRODUCT = Pattern.compile("^(?:请(?:你)?|麻烦(?:你)?|把)?[^,，。!?？]{1,22}(?:改|核|整理|整|填|写|修|算)(?:好|完)(?:后)?(?:再)?(?:发|传|交)(?:给)?我");
    private static final Pattern EVENT_CLOCK = Pattern.compile("^(明早|明晚|明天(?:上午|下午|晚上|早上)|今晚|后天(?:上午|下午|晚上))[^,，。]{1,12}?(?:开播|直播|开会|开场|开门|出发|上课|开工)前$");
    private static final Pattern EXECUTION_CLOCK = Pattern.compile("^(?:你|请你|麻烦你)?([一二两三四五六七八九十零0-9]{1,3}点(?:半|[一二两三四五六七八九十零0-9]+分?)?)(?:前)?(?:先|记得|帮我|替我|把|请)");

    /** Attribute a schedule to the action in its own clause before the whole-message fallback. */
    private static Reading executionClauses(String plain) {
        String[] parts = BREAK.split(plain);
        if (parts.length < 2) return null;
        String head = parts[0].strip();
        if (ON_SITE.matcher(head).find() && PURPOSE_TIME.matcher(parts[parts.length - 1].strip()).find()
                && !REQUEST.matcher(parts[parts.length - 1]).find()
                && !LATER.matcher(plain.substring(0, plain.lastIndexOf(parts[parts.length - 1]))).find()) {
            return skip("动作需要当场完成，后面的时间仅指用途");
        }
        if (ASSIGNMENT_EXCLUSION.matcher(plain).find() || BLOCK_ASSIGNMENT.matcher(plain).find()
                || SUBORDINATE.matcher(plain).find() || UNSET.matcher(plain).find()) return null;
        if (HOLD.matcher(head).find()) return explicitScheduledDuty(parts[1].strip());
        Matcher event = EVENT_CLOCK.matcher(head);
        Matcher action = EXECUTION_CLOCK.matcher(parts[1].strip());
        if (event.matches() && action.find() && parts[1].length() > action.end()
                && !parts[1].matches(".*(?:你说|再商量|看情况|还没定).*")) {
            return new Reading(Outcome.CREATE, plain, event.group(1) + action.group(1), 0, "以交办动作的钟点提醒");
        }
        return null;
    }

    private static Reading explicitScheduledDuty(String plain) {
        String instruction = LOGISTIC_SUFFIX.matcher(plain).replaceFirst("");
        int comma = instruction.indexOf(',');
        if (comma >= 0 && PREFACE.matcher(instruction.substring(0, comma)).matches()
                && !SUBORDINATE.matcher(instruction.substring(0, comma)).find()) {
            instruction = instruction.substring(comma + 1).strip();
        }
        // Time can precede the recipient or follow it ("你明早..." / "明早你...").
        Matcher prefix = DIRECT_PREFIX.matcher(instruction);
        boolean addressedBeforeTime = prefix.find();
        if (addressedBeforeTime) instruction = instruction.substring(prefix.end());
        Matcher clock = LATER.matcher(instruction);
        if (!clock.lookingAt() || !TaskRules.hasSchedule(clock.group())) return null;
        String subject = instruction.substring(clock.end()).stripLeading();
        String addressed = AT_PLACE.matcher(subject).replaceFirst("");
        Matcher request = REQUEST_HEAD.matcher(addressed);
        String action;
        if (request.find()) action = addressed.substring(request.end());
        else if (addressedBeforeTime || !addressed.equals(subject) && PICKUP.matcher(addressed).find()) action = addressed;
        else return null;
        boolean clarification = action.matches("^(?:先)?(?:确认|问清|问一下|查清|核实).{2,}");
        String head = BREAK.split(action, 2)[0];
        if (head.length() < 2 || !HANDLING.matcher(action).find() || ASSIGNMENT_EXCLUSION.matcher(instruction).find()
                || (!clarification && (BLOCK_ASSIGNMENT.matcher(instruction).find()
                    || instruction.matches(".*(?:还是|谁去|你去不去|了没|过没|了吗|了么|没有[?？]|我(?:负责|会去)).*")))) return null;
        return new Reading(Outcome.CREATE, plain, clock.group(), 0, "执行时间和明确交办出现在同一分句");
    }

    private static final Pattern EVERY_MEMBER = Pattern.compile("每(?:个)?人|各自|每位");
    private static final Pattern COLLECT = Pattern.compile("交(?:给|到|上来|一份)|提交|上交|上传|私发|登记|填写|填报");
    private static final Pattern RESTRICTED = Pattern.compile("只(?:需|限|有|要)|仅|除外|不用|豁免|免交|视情况|自愿|如果|要是|还没定|示例|以前|昨天|已经|是否|[？?]");

    private static boolean assignedToAnother(MonitoringRules.Channel channel, String body) {
        Matcher worker = NAMED_WORKER.matcher(body);
        return worker.find() && !channel.recipients().isOwnName(worker.group(1))
                && !SEPARATE.matcher(body).find() && !EVERY_MEMBER.matcher(body).find();
    }

    private static Reading broadcast(MonitoringRules.Channel channel, String original, String plain) {
        Matcher all = ALL_START.matcher(plain);
        if (!all.find()) return null;
        String rest = plain.substring(all.end());
        Matcher named = MENTION.matcher(rest);
        if (!named.find()) {
            if (assignedToAnother(channel, rest)) return skip("公告明确指定其他经办人");
            if (EVERY_MEMBER.matcher(rest).find() && COLLECT.matcher(rest).find()
                    && TaskRules.hasSchedule(rest) && !DISQUALIFY.matcher(rest).find()
                    && !RESTRICTED.matcher(rest).find() && !UNSET.matcher(rest).find()
                    && !rest.matches(".*(?:除了|不含|以外|值班(?:的|人员|同事)|报名的|轮到|不用来|代收|原计划|的话).*"))
                return new Reading(Outcome.CREATE, original, time(rest), 0, "全员各自完成明确的交付");
            return null;
        }
        if (!channel.recipients().isOwnName(named.group(1))) return null;
        String duty = rest.substring(0, named.start());
        String personal = rest.substring(named.end());
        if (personal.contains("@") || SEPARATE.matcher(personal).find()) return null;
        String[] clauses = personal.split("[。；;！!？?\\n]+", 2);
        if (clauses.length == 2 && !clauses[1].isBlank()) return null;
        if (EXEMPT.matcher(personal).find()) return skip("全体要求中本人已明确豁免");
        if ((INCLUDED.matcher(personal).find() || duty.matches("(?s).*(?:包括|包含)\\s*$"))
                && OBLIGATION.matcher(duty).find() && ACTION.matcher(duty).find()
                && !DISQUALIFY.matcher(duty).find()) {
            return new Reading(Outcome.CREATE, original, time(duty), 0, "原文明确要求全员且点明包括本人");
        }
        return null;
    }

    private static Owner owner(MonitoringRules.Channel channel, String text) {
        Owner answer = Owner.UNKNOWN;
        Matcher at = MENTION.matcher(text);
        while (at.find()) {
            String name = at.group(1);
            boolean mine = channel.recipients().isOwnName(name);
            int next = text.indexOf('@', at.end());
            String tail = text.substring(at.end(), next < 0 ? text.length() : next);
            String lead = text.substring(Math.max(0, at.start() - 8), at.start());
            if (HANDOFF.matcher(tail).find() || RESPONSIBLE.matcher(lead).find()) {
                answer = mine && !FYI.matcher(tail).find() && !FYI_ONLY.matcher(tail).find() ? Owner.SELF : Owner.OTHER;
            } else if (mine && FYI.matcher(tail).find() && answer != Owner.SELF) answer = Owner.OTHER;
        }
        return answer;
    }

    private Frame frame(MonitoringRules.Channel channel, List<NotificationHistory.Turn> prior) {
        int i = prior.size() - 1;
        if (i > 0 && BRIDGE.matcher(prior.get(i).body()).matches()) i--;
        if (i < 0) return new Frame(Kind.ORDINARY, Owner.UNKNOWN, "", 0);
        String text = MonitoringRules.normalize(prior.get(i).body());
        String plain = QUOTE.matcher(text).replaceAll(" ");
        Kind kind = model.interpret(plain);
        if (EXAMPLE.matcher(plain).find() && !EDIT.matcher(plain).find() && !RESET.matcher(plain).find()) kind = Kind.EXAMPLE;
        if (plain.matches(".*(?:得你办|交给你办|请你负责|由你来做).*") && !EXAMPLE.matcher(plain).find()
                && !plain.matches(".*(?:例句|示例|练习|话术|模拟|比如|假设).*")) kind = Kind.ORDINARY;
        if (UNSET.matcher(plain).find()) kind = Kind.UNRESOLVED;
        if (RESET.matcher(plain).find() || EDIT.matcher(plain).find()) {
            if (kind == Kind.EXAMPLE) kind = Kind.ORDINARY;
        }
        return new Frame(kind, owner(channel, plain), text, prior.get(i).time());
    }

    private static Reading skip(String why) { return new Reading(Outcome.SKIP, "", "", 0, why); }
    private static Reading keep(String text) { return new Reading(Outcome.STANDALONE, text, "", 0, "本句独立判断"); }

    Reading read(MonitoringRules.Channel channel, String original, List<NotificationHistory.Turn> prior) {
        original = TaskRules.assignmentText(original, false);
        Reading reading = resolve(channel, original, prior);
        boolean timedByContext = reading.reference() > 0 && TaskRules.hasSchedule(reading.timing());
        if (reading.outcome() != Outcome.SKIP && !timedByContext && TaskRules.isUntimedErrand(original)) {
            return skip("顺路交办没有可用于提醒的时间");
        }
        if (reading.outcome() == Outcome.STANDALONE && assignments != null && original.length() <= 512) {
            String previous = prior.isEmpty() ? "" : prior.get(prior.size() - 1).body();
            double odds = assignments.logOdds(channel, previous, original);
            // Do not infer the contents of a quote, a missing antecedent or another person's duty.
            if (odds < -3.0) return skip("表达更符合陈述、举例或其他人的计划");
            if (odds > 3.0 && !QUOTE.matcher(original).find() && !TaskRevision.pointer(channel, original)) {
                boolean group = channel.kind() == RecipientRules.Context.GROUP;
                String duty = group ? channel.recipients().personalClause(original) : original;
                if (!duty.isBlank() && !duty.contains("@") && !UNSET.matcher(duty).find()
                        && !BLOCK_ASSIGNMENT.matcher(duty).find() && !FYI_ONLY.matcher(duty).find()
                        && !DISQUALIFY.matcher(duty).find() && !NOW.matcher(duty).find()
                        && !RESTRICTED.matcher(duty).find() && !TaskRules.isUntimedErrand(duty)
                        && (TaskRules.hasSchedule(duty) || REQUEST_RESULT.matcher(duty).find())
                        && HANDLING.matcher(duty).find()
                        && channel.route(original).action() != RecipientRules.Action.AUTO) {
                    return new Reading(Outcome.CREATE, duty, time(duty), 0, "通知中有可定位的交办动作，表达模型判断为本人待办");
                }
            }
        }
        return reading;
    }

    private Reading resolve(MonitoringRules.Channel channel, String original, List<NotificationHistory.Turn> prior) {
        if (!NotificationHistory.readable(original)) return skip("通知没有完整可读正文");
        if (TaskRevision.statusQuestion(channel, original)) return skip("仅询问原事项是否取消");
        boolean pointer = TaskRevision.pointer(channel, original);
        String plain = QUOTE.matcher(MonitoringRules.normalize(original)).replaceAll(" ");
        Frame frame = frame(channel, prior);
        if (QUOTE.matcher(original).find() && EXAMPLE_LABEL.matcher(plain).find()
                && !EDIT.matcher(plain).find() && !RESET.matcher(plain).find()) return skip("引文被标明是示范用语");
        boolean explicitReset = RESET.matcher(plain).find();
        if (!explicitReset && EXAMPLE.matcher(plain).find()) return skip("当前发言是示范");
        boolean reset = explicitReset || EDIT.matcher(plain).find();
        if (!reset && (frame.kind == Kind.EXAMPLE || EXAMPLE.matcher(plain).find()
                || MonitoringRules.isNonTaskContinuation(frame.context, plain))) return skip("示范或未落实的前文");
        boolean group = channel.kind() == RecipientRules.Context.GROUP;
        if (group) {
            Reading membership = broadcast(channel, original, plain.stripLeading());
            if (membership != null) return membership;
        }
        boolean explicitSelf = false;
        if (group && plain.contains("@")) {
            Matcher address = MENTION.matcher(plain.stripLeading());
            if (!address.lookingAt() || !channel.recipients().isOwnName(address.group(1))) return pointer ? skip("分工说明缺少具体事项") : keep(original);
            String addressed = plain.stripLeading().substring(address.end()).stripLeading();
            if (addressed.contains("@") || FYI.matcher(addressed).find()) return pointer ? skip("没有可核实的具体事项和经办人") : keep(original);
            plain = addressed;
            explicitSelf = true;
        }
        if (explicitSelf && assignedToAnother(channel, plain) && (FYI_ONLY.matcher(plain).find() || plain.contains("知道一下"))) return skip("经办人为他人，本人只知悉");
        if (!reset && !explicitSelf && group && frame.owner == Owner.OTHER) return skip("前文交给其他人");
        boolean owned = !group || explicitSelf || !reset && frame.owner == Owner.SELF;
        boolean vague = pointer || REFER.matcher(plain).find() && !DELIVERY.matcher(plain).find();
        if (vague) {
            Matcher openDuty = PRIVATE_DUTY.matcher(frame.context);
            if (!group && pointer && frame.kind == Kind.ORDINARY && openDuty.find()
                    && !DISQUALIFY.matcher(frame.context).find() && !UNSET.matcher(frame.context).find()
                    && DELIVER.matcher(openDuty.group(1)).find() && TaskRules.hasSchedule(frame.context)) {
                return new Reading(Outcome.CREATE, frame.context.replace("需要有人", "").strip(), time(frame.context), frame.time, "同一人先说明具体事项和时间，随后明确交办");
            }
            Matcher named = TOPIC.matcher(frame.context);
            if (!owned || reset || frame.kind == Kind.UNRESOLVED || UNSET.matcher(plain).find() || !named.find()) return skip("缺少可核实的具体事项");
            String detail = named.group(1);
            // A prior instruction already eligible on its own must not create a second card.
            if (!ACTION.matcher(detail).find() || DISQUALIFY.matcher(frame.context).find()
                    || channel.route(frame.context).action() == RecipientRules.Action.AUTO) return skip("没有独立新增事项");
            return new Reading(Outcome.CREATE, detail, time(plain), 0, "指代对应同一发言人明确说明的事项");
        }
        if (explicitSelf && frame.kind != Kind.LIVE && !EXAMPLE.matcher(plain).find()
                && !UNSET.matcher(plain).find() && !plain.matches(".*(?:[？?]|要不|如果|要是|假如|可能|据说|比如|举例|听说|也许|难道|不是|没有|不用你|不必|无需).*")) {
            String[] parts = plain.split("[，,；;。]");
            if (parts.length >= 2) {
                String duty = parts[parts.length - 1].strip();
                String previous = parts[parts.length - 2].strip();
                if (TRANSFER.matcher(previous).find() && SECOND_DUTY.matcher(duty).matches()
                        && !time(duty).isEmpty() && ACTION.matcher(duty).find() && !DISQUALIFY.matcher(duty).find()) {
                    return new Reading(Outcome.CREATE, duty, time(duty), 0, "改派后本人负责的独立交付");
                }
            }
        }
        if (owned && (!group || explicitSelf) && frame.kind != Kind.LIVE && !QUOTE.matcher(original).find()
                && !plain.contains("@")) {
            Reading scoped = executionClauses(plain);
            if (scoped != null) return scoped;
            if (WORK_PRODUCT.matcher(plain).find() && !BLOCK_ASSIGNMENT.matcher(plain).find()
                    && !NOW.matcher(plain).find() && !DISQUALIFY.matcher(plain).find()
                    && !ASSIGNMENT_EXCLUSION.matcher(plain).find() && !SUBORDINATE.matcher(plain).find()
                    && !plain.matches("^(?:我|他|她|小.{1,2}说|老.{1,2}说).*")) {
                return new Reading(Outcome.CREATE, original, time(plain), 0, "加工完成后明确要求交付结果");
            }
            String duty = OTHER_PART.split(plain, 2)[0];
            Reading explicit = explicitScheduledDuty(duty);
            if (explicit != null) return explicit;
        }
        Reading scheduled = scheduledAssignment(owned, group, explicitSelf, frame, original, plain);
        if (scheduled != null) return scheduled;
        if (DISQUALIFY.matcher(plain).find() || UNSET.matcher(plain).find()) return keep(original);
        // An editorial request operates on the document itself. Quoted commands are already masked.
        boolean delegated = REQUEST_RESULT.matcher(plain).find() && !NON_REQUEST.matcher(plain).find();
        if (owned && delegated && plain.matches(".*(?:长宽|净宽|尺寸|宽度|直径).{0,12}(?:帮忙|帮我|麻烦).{0,3}(?:量|测)一下.*")
                && !NON_REQUEST.matcher(plain).find() && !NOW.matcher(plain).find() && frame.kind != Kind.LIVE)
            return new Reading(Outcome.CREATE, original, time(plain), 0, "请求实际测量具体对象");
        if (owned && delegated && frame.kind != Kind.LIVE && !NOW.matcher(plain).find()
                && (DOCUMENT.matcher(plain).find() && REVISION.matcher(plain).find() && HAND_BACK.matcher(plain).find()
                    || DIMENSION.matcher(plain).find())) {
            return new Reading(Outcome.CREATE, original, time(plain), 0, "本人被要求交付修改稿或实测数值");
        }
        boolean live = false;
        boolean laterAction = false;
        boolean followUp = false;
        String executionTime = "";
        String looseTime = "";
        boolean now = false;
        for (String part : BREAK.split(plain)) {
            boolean physical = PHYSICAL.matcher(part).find();
            String when = time(part);
            boolean purpose = USE.matcher(part).find();
            if (HOLD.matcher(part).find()) { now = false; looseTime = ""; continue; }
            boolean atOnce = NOW.matcher(part).find();
            if (physical) {
                if (atOnce || now) live = true;
                if (!atOnce && !purpose && (!when.isEmpty() || !looseTime.isEmpty())) {
                    laterAction = true;
                    executionTime = when.isEmpty() ? looseTime : when;
                }
            } else if (!when.isEmpty() && ACTION.matcher(part).find() && !purpose) followUp = true;
            now = atOnce && !physical;
            looseTime = !purpose && !physical && !ACTION.matcher(part).find() && !when.isEmpty()
                    && part.strip().length() <= when.length() + 6 ? when : "";
        }
        boolean physical = PHYSICAL.matcher(plain).find();
        if (physical && !laterAction && !followUp && (live || !reset && frame.kind == Kind.LIVE)) return skip("当场执行");
        boolean requested = REQUEST.matcher(plain).find();
        if (owned && requested && MEASURE.matcher(plain).find() && !live && frame.kind != Kind.LIVE
                && !NOW.matcher(plain).find() && !plain.contains("怎么") && !plain.contains("量过")) {
            return new Reading(Outcome.CREATE, original, time(plain), 0, "明确请本人测量并交付具体数值");
        }
        boolean futureFrame = !reset && frame.kind == Kind.APPOINTMENT;
        Matcher leadingTime = LATER.matcher(plain);
        String verbPhrase = leadingTime.lookingAt() ? TIME_SUFFIX.matcher(plain.substring(leadingTime.end())).replaceFirst("") : plain;
        // A previous assignment does not make the recipient responsible for another person's subsequent action.
        boolean imperative = ACTION.matcher(verbPhrase).lookingAt() || REQUEST.matcher(verbPhrase).lookingAt()
                || MOTION_REQUEST.matcher(verbPhrase).find();
        boolean assigned = !reset && frame.owner == Owner.SELF && (!group || imperative);
        Matcher explicitDuty = DIRECT_DUTY.matcher(verbPhrase);
        if (explicitSelf && explicitDuty.find() && !live && !NOW.matcher(plain).find()) {
            String duty = verbPhrase.substring(explicitDuty.end());
            if (ACTION.matcher(duty).lookingAt() && TaskRules.notificationTask("请你" + duty) != null
                    && !time(plain).isEmpty() && !NON_REQUEST.matcher(plain).find()) {
                return new Reading(Outcome.CREATE, original, time(plain), 0, "本人被点名负责具体事项");
            }
        }
        boolean independent = ACTION.matcher(plain).find() && (requested || assigned || futureFrame)
                && (!group || explicitSelf || imperative);
        if (owned && independent && (laterAction || futureFrame && (physical || DELIVERY.matcher(plain).find())
                || assigned && (!time(plain).isEmpty() || DELIVERY.matcher(plain).find()))) {
            String deadline = !executionTime.isEmpty() ? executionTime : time(plain);
            boolean inheritedTime = deadline.isEmpty() && futureFrame;
            if (inheritedTime) {
                Matcher dates = LATER.matcher(frame.context);
                if (dates.find()) {
                    deadline = dates.group();
                    if (dates.find() && !deadline.equals(dates.group())) deadline = "";
                }
            }
            return new Reading(Outcome.CREATE, original, deadline, inheritedTime ? frame.time : 0, "本人交办和执行时点可分别核实");
        }
        // Without a promised visit or a deliverable, a deictic movement instruction is poor evidence of a future job.
        if (!group && REPOSITION.matcher(plain).find() && DEICTIC.matcher(plain).find()
                && !TaskRules.hasSchedule(plain) && !DEFER.matcher(plain).find() && !DELIVERY.matcher(plain).find()
                && !SEPARATE.matcher(plain).find() && !futureFrame && !TaskRules.hasSchedule(frame.context)
                && !DEFER.matcher(frame.context).find()) return skip("方位调整缺少后续履约证据");
        return keep(original);
    }

    private static Reading scheduledAssignment(boolean owned, boolean group, boolean explicitSelf,
                                               Frame frame, String original, String plain) {
        // A scheduled visit and the attached request may be in different clauses.
        // Evaluate the time and recipient together, before the isolated sentence fallback.
        if (owned && (!group || explicitSelf) && frame.kind != Kind.LIVE && !plain.contains("@")
                && !BLOCK_ASSIGNMENT.matcher(plain).find() && !UNSET.matcher(plain).find()
                && !NOW.matcher(plain).find() && TaskRules.hasSchedule(plain)) {
            String duty = plain;
            int separate = duty.lastIndexOf(';');
            if (separate >= 0 && duty.substring(separate + 1).stripLeading().startsWith("你"))
                duty = duty.substring(separate + 1).strip();
            String[] owners = SPLIT_OWN.split(duty, 2);
            if (owners.length == 2) duty = owners[0];
            if (DIRECTED.matcher(duty).find() && DELIVER.matcher(duty).find()
                    && !DISQUALIFY.matcher(duty.replaceFirst("((?:打电话|致电).{0,6}确认.{1,24})到了没有[。.]?$", "$1")).find()
                    && !QUOTE.matcher(original).find()
                    && !TaskRules.isUntimedErrand(duty)
                    && !duty.matches(".*(?:不是让你|不是叫你|不要你|不用你|你说过|你说你|听他说|他让我|之前请|昨天请|有空吗|能去吗|了吗|了么|好了没|是否有空|没空|也不一定|我打算|我想|是我|他来|小.{1,3}(?:负责|来办)|(?<![帮替让叫喊])我去|(?<![帮替让叫喊])我来|我给你|我帮你|我替你|听说|顺便说|到了没有[？?]|已经|要是(?!.*路过)).*")) {
                return new Reading(Outcome.CREATE, duty, time(duty), 0, "交办对象、具体动作和执行时间可核实");
            }
        }
        return null;
    }

    private static final Pattern ACTION_CLOCK = Pattern.compile(
            "(今天|明天|明儿|后天|大后天|明早|明晚|今晚|(?:下周|周|星期|礼拜)[一二三四五六日天])?"
            + "(凌晨|早上|上午|中午|下午|傍晚|晚上)?"
            + "([零一二两三四五六七八九十0-9]{1,3}点(?:一刻|三刻|半|[零一二两三四五六七八九十0-9]+分?)?|[0-9]{1,2}:[0-9]{2})");
    private static final Pattern EVENT = Pattern.compile("碰头|见面|开播|直播|开会|开场|开门|出发|上课|开工|要用|还用|才用|用得上|要结果|要交进展|要听进度|要汇报|截止|开演|开始|开赛|开席");
    private static final Pattern OTHER_OWNER = Pattern.compile(
            "^(?:我(?:会|要|来|自己|负责|准备|打算|到时候|明|后天|周|今晚)|他(?:会|来|负责)|她(?:会|来|负责))"
            + "|(?:由|让|交给|改派给)(?:小|老|阿).{1,4}(?:负责|去|来|核|办|做|处理|接手)"
            + "|(?:小|老|阿)[\\p{IsHan}]{1,3}(?:负责|接手|来办|去办|来做|处理|去取|去交|去送|会去)"
            + "|(?:由|交给).{1,7}(?:负责|接手|办理)$|^(?:由|改由|安排给)(?!你).{1,12}(?:去|来|办|做|负责)|^(?:他|她|我)(?:去|来|已经|刚|这边会)|^(?:小|老|阿).{1,3}(?:明天|明早|明晚|去|来|会)");
    private static final Pattern NO_DUTY = Pattern.compile(
            "知会|知悉|抄送|同步给你|给你同步|跟你说一声|让你知道|留个底|仅供参考|免交|免填|免报|免参加|你.{0,5}(?:不用|无需|不必)|不用你|不归你|你只管看|你看一下就好");
    private static final Pattern YOUR_ACTION = Pattern.compile(
            "你(?:负责|来|去|先|再|把|帮|替|记得|务必|到)|请(?:你|帮|替|把|在)|帮我|帮忙|替我|麻烦|劳烦|辛苦|拜托|记得|别忘|劳驾");
    private static final Pattern POLITE = Pattern.compile(
            "你(?:能不能|能|可以|可不可以|方便|能否|能帮忙)|能否|能不能|能请|能麻烦|方便.{0,20}(?:帮忙|帮我|替我)|方便的话|可不可以|可以吗|方便吗|行吗|好不好|好吗|可以不");
    private static final Pattern UNCERTAIN = Pattern.compile(
            "还是(?:我|你|他|她)|要不要|谁去|谁来|是否有空|还没定|暂时别|没决定|不用|取消|作废|发错|复制错|举例|例句|示例|原话|听说|据说|假设|如果|也许|已经|刚刚|过了没|了吗|过吗|有没有|怎么写|能不能用|你说过|不用管");
    private static final Pattern CONCRETE = Pattern.compile(
            "把.{1,30}(?:交|送|放|改|拿|带|发|关|录|传|寄|收|补|填|排|换|贴|拍|整理|修|核|还|搬|装|切|写)|"
            + "取|拿|送|去|交|发|传|寄|领|拍|测|量|核|整理|签|确认|联系|问|回电|打.{0,5}电话|续|报|接|试|关|检查|打印|修|订|买|填|登记|提交|清点|录入|预约|还给|更换|清理|带|改|换|通知|转给|加一层|贴|排一下|标在|列份|打给|扫成|扫描|封好|分袋|算|列出|出一版|挑出");
    private static final Pattern IMMEDIATE = Pattern.compile("现在|正(?:在|往|扶|拿|读|搬|要|封|拧|端|踩|绑|拍)|马上|眼前|手边|快(?:点|把|帮|掉|倒)|扶住|按住|摁住|先托|别松手|就按快门|要滑|要翻|要松|先抵住|就在旁边");
    private static final Pattern RETURN_RESULT = Pattern.compile("发我|发来|发给我|告诉我|回我|转我|发群里|列给|交给我|报给我|给我回|发一份给我|发过来|回个数|报个(?:总)?数|写给我|给我个答复|发给我");

    private record ActionClock(String date, String period, String clock) {
        String text() { return date + period + clock; }

        static ActionClock parse(Matcher m, ActionClock context) {
            String day = m.group(1);
            String period = m.group(2);
            if (day == null && context != null) {
                day = context.date;
                if (period == null && !m.group(3).contains(":")) period = context.period;
            }
            if ("明儿".equals(day)) day = "明天";
            if ("明晚".equals(day) || "今晚".equals(day) || "明早".equals(day)) {
                period = day.equals("明早") ? "早上" : "晚上";
                day = day.equals("今晚") ? "今天" : "明天";
            }
            return new ActionClock(day == null ? "" : day, period == null ? "" : period, m.group(3));
        }
    }

    private enum Responsibility { RECIPIENT, OTHER, INFORMATION, UNSPECIFIED }
    private record ActionPart(String text, Responsibility owner, ActionClock when, boolean background) {}

    private static List<ActionPart> actions(String text) {
        List<ActionPart> parts = new ArrayList<>();
        ActionClock context = null;
        for (String raw : BREAK.split(text)) {
            String clause = raw.strip();
            if (clause.isEmpty()) continue;
            // Degree complements such as “挪一点” describe distance, not 01:00.
            Matcher clock = ACTION_CLOCK.matcher(clause.replaceAll("(?<=[高低大小挪移动远近快慢亮暗])一点", "少许"));
            ActionClock when = null;
            String action = clause;
            if (clock.find()) {
                when = ActionClock.parse(clock, context);
                context = when;
                action = clause.substring(0, clock.start()) + clause.substring(clock.end());
                action = action.replaceFirst("^(?:之前|前|时|的时候)", "");
            }
            Responsibility owner = Responsibility.UNSPECIFIED;
            if (NO_DUTY.matcher(action).find()) owner = Responsibility.INFORMATION;
            else if (OTHER_OWNER.matcher(action).find()) owner = Responsibility.OTHER;
            else if (YOUR_ACTION.matcher(action).find() || POLITE.matcher(action).find()
                    || action.startsWith("你") || action.startsWith("把")) owner = Responsibility.RECIPIENT;
            boolean background = EVENT.matcher(action).find() && owner != Responsibility.RECIPIENT;
            if (owner == Responsibility.UNSPECIFIED && action.startsWith("先") && CONCRETE.matcher(action).find()) {
                owner = Responsibility.RECIPIENT;
            }
            parts.add(new ActionPart(clause, owner, when, background));
        }
        return parts;
    }

    /** Each addressed scope is evaluated independently. A rejected scope must never
     * fall through to a second pass over the original group announcement. */
    List<Candidate> recognize(MonitoringRules.App app, MonitoringRules.Channel channel, String body,
                              List<NotificationHistory.Turn> prior) {
        boolean group = app == MonitoringRules.App.WECHAT && channel.kind() == RecipientRules.Context.GROUP;
        if (!group && channel.kind() == RecipientRules.Context.GROUP) return candidates(channel, body, read(channel, body, prior));
        List<String> scopes = group ? channel.recipients().mentionedDuties(body) : List.of(body);
        if (scopes.isEmpty()) return List.of();
        if (group && (EXAMPLE.matcher(body).find() || EXAMPLE_LABEL.matcher(body).find()
                || body.contains("发错群") || body.contains("复制错群"))) return List.of();
        var result = new ArrayList<Candidate>();
        var direct = group ? MonitoringRules.notification(List.of(), "", channel.title(), false) : channel;
        for (String scope : scopes) {
            String text = TaskRevision.newAssignment(MonitoringRules.normalize(scope));
            if (text.isBlank()) continue;
            if (group) {
                List<String> mine = new ArrayList<>();
                boolean excluded = false;
                boolean assigned = false;
                for (ActionPart part : actions(text)) {
                    if (part.owner == Responsibility.OTHER || part.owner == Responsibility.INFORMATION) {
                        excluded = true;
                    } else if (!excluded || part.owner == Responsibility.RECIPIENT) {
                        mine.add(part.text);
                        assigned |= part.owner == Responsibility.RECIPIENT;
                    }
                }
                if (excluded) {
                    if (!assigned) continue;
                    text = String.join(",", mine);
                }
            }
            Frame frame = frame(channel, prior);
            if (frame.kind == Kind.EXAMPLE && !RESET.matcher(text).find()) continue;
            if (MonitoringRules.isNonTaskContinuation(frame.context, text)) continue;
            if (!group && text.matches("今天先放着[, ]*明晚再(?:做|弄|处理)[吧。!]*")) {
                // Only reuse one concrete request from the immediately preceding, same-speaker preview.
                if (!prior.isEmpty() && frame.kind == Kind.ORDINARY && frame.owner != Owner.OTHER) {
                    String previous=prior.get(prior.size()-1).body();
                    if (previous.matches("(?:请你|麻烦你|帮我|你帮我|记得).{3,52}")
                            && !TaskRules.hasSchedule(previous) && !previous.matches(".*[，,;；?？@].*")
                            && CONCRETE.matcher(previous).find() && TaskRules.notificationTask(previous)!=null) {
                        String resolved="明晚"+previous;
                        result.add(new Candidate(text+" "+previous,resolved,new TaskRules.Match(resolved,"明晚"),0));
                    }
                }
                continue;
            }
            // Resolve ownership on both sides of a leading period. Otherwise a
            // configured time could turn the sender's plan into the recipient's task.
            if (SuggestionPolicy.namesPeriod(text) && BREAK.split(text).length == 1) {
                String action = SuggestionPolicy.afterPeriod(text);
                if (OTHER_OWNER.matcher(text).lookingAt() || OTHER_OWNER.matcher(action).lookingAt()
                        || action.matches("^我(?:顺便|顺路|帮你|替你).*")) continue;
            }
            // Keep the condition, purpose or named object that clause extraction can discard.
            if (frame.kind != Kind.LIVE && !EXAMPLE.matcher(text).find() && !QUOTE.matcher(text).find()
                    && SuggestionPolicy.wholeRequest(text)) {
                result.add(new Candidate(text, text, new TaskRules.Match(text, ""), 0));
                continue;
            }
            // Never turn the detached consequence of an unresolved condition into a firm order.
            if (text.matches("^(?:如果|假如|要是).+[,，].*") && !text.matches("^(?:如果|要是)(?:方便|可以|不忙|有空|不介意).*")) continue;
            List<Candidate> planned = plannedActions(text, group, frame);
            if (planned != null) result.addAll(planned);
            else {
                boolean single = !BREAK.matcher(text.replaceFirst("[。!]+$", "")).find();
                String wording = single ? SuggestionPolicy.assignmentWording(text) : text;
                var recognized = candidates(direct, wording, read(direct, wording, prior));
                if (!wording.equals(text) && recognized.size() == 1) {
                    result.add(new Candidate(text, text, new TaskRules.Match(text, ""), recognized.get(0).reference()));
                } else result.addAll(recognized);
            }
        }
        return result;
    }

    // null delegates genuinely undecided language to the existing model and rules.
    private static List<Candidate> plannedActions(String text, boolean addressed, Frame frame) {
        if (QUOTE.matcher(text).find() || EXAMPLE.matcher(text).find() || TaskRules.isUntimedErrand(text)
                || frame.kind == Kind.LIVE || !NotificationHistory.readable(text)) return null;
        List<ActionPart> parts = actions(text);
        boolean event = parts.stream().anyMatch(ActionPart::background);
        boolean now = IMMEDIATE.matcher(text).find();
        boolean timedAction = parts.stream().anyMatch(p -> !p.background && p.when != null);
        boolean onlyPurpose = parts.stream().anyMatch(p -> PURPOSE_TIME.matcher(p.text).find())
                && parts.stream().noneMatch(p -> !p.background && (p.when != null || LATER.matcher(p.text).find()));
        if (!timedAction && (onlyPurpose && !DEFER.matcher(text).find()
                || now && event && !DEFER.matcher(text).find()
                || now && text.contains("眼前") && !RETURN_RESULT.matcher(text).find())) return List.of();
        if (text.matches(".*的.{1,10}(?:有点|挺|还挺|真)(?:大|小|多|少|贵|便宜|好看)[啊呀呢。!]*")) return List.of();
        if (text.matches(".*(?:先商量|还在商量|还是先等|还没决定做不做).*")) return List.of();
        if (!timedAction && text.matches(".*(?:先|快|现在).{0,16}(?:关小|关掉|扶住|抓住|按住).{0,24}(?:脱了|漏了|喷了|要倒|要掉|滑了).*")) return List.of();
        // An arrangement with a third party can already be complete while the
        // recipient still has a future job. Keep status language local to its clause.
        String conditions = text.replaceAll("[,。](?:我已经(?:和|跟|给)[^,。]*|现在先不用管)[。!]*$", "")
                .replaceFirst("^之前没说清楚,现在定了,", "")
                .replaceAll("((?:核对|核一下|核实|确认|查清|问清)[^,。]{0,24})有没有", "$1结果")
                .replace("没定下来的", "").replaceAll("(?:告诉我|问问).{0,20}(?:有没有办成|好了没)", "反馈结果");
        if (UNCERTAIN.matcher(conditions).find() || UNSET.matcher(conditions).find() || SUBORDINATE.matcher(conditions).find()
                || conditions.matches(".*(?:说过|你说|原计划|计划中|暂时不|别再|先别|到时候再说|不用管|打个比方|假装|要是|可能|好像|不确定|还没决定).*")) return null;
        // A meeting clock is background. Keep a second request's own period,
        // inheriting only the day, as with "明早取件，下午发资料".
        if (parts.size() == 2 && !text.contains("?")) {
            ActionPart first = parts.get(0), second = parts.get(1);
            String day = TaskRules.leadingDay(first.text);
            if (!day.isEmpty() && periodRequest(second) && !TaskRules.hasDate(second.text)) {
                String next = day + second.text;
                var later = new Candidate(second.text, next, new TaskRules.Match(next, ""), 0);
                if (first.background) return List.of(new Candidate(text, text, later.match(), 0));
                if (periodRequest(first)) return List.of(
                        new Candidate(first.text, first.text, new TaskRules.Match(first.text, ""), 0), later);
            }
        }
        boolean polite = POLITE.matcher(text).find();
        List<Candidate> planned = new ArrayList<>();
        for (ActionPart part : parts) {
            if (part.background || part.when == null || part.owner == Responsibility.OTHER
                    || part.owner == Responsibility.INFORMATION || !CONCRETE.matcher(part.text).find()) continue;
            if (part.owner != Responsibility.RECIPIENT && !addressed) continue;
            if (part.text.matches(".*(?:我来|我去|我负责|我会|我自己|改由|由他|由她|让他|让她|别去|别发|别交|别拿|不用|不必|只需知道).*")
                    && !part.text.matches(".*(?:帮|替)我去.*")) continue;
            if (part.when.date.isEmpty() && !event && !polite && !addressed) continue;
            if (text.contains("?") && !polite) continue;
            if (text.matches(".*(?:你能|你可以|你方便).{0,15}(?:来吗|去吗|有空吗).*")
                    && !REQUEST_RESULT.matcher(text).find()) continue;
            if (part.text.matches(".*(?:那个|那件事|上一条|那份).{0,5}(?:处理|办一下|弄好).*")) continue;
            String when = part.when.text();
            planned.add(new Candidate(part.text, part.text, new TaskRules.Match(part.text, when), 0));
        }
        if (!planned.isEmpty()) {
            if (planned.size() == 1) {
                Candidate task = planned.get(0);
                return List.of(new Candidate(text, text, task.match, 0));
            }
            return planned;
        }
        if (!now && !text.contains("?") && REQUEST_RESULT.matcher(text).find()
                && (RETURN_RESULT.matcher(text).find() || text.matches(".*列.{0,12}(?:清单|明细|名单).*")) && !TaskRules.hasSchedule(text)
                && !DISQUALIFY.matcher(conditions).find() && !REFER.matcher(text).find()
                && parts.stream().anyMatch(p -> p.owner == Responsibility.RECIPIENT && CONCRETE.matcher(p.text).find())) {
            return List.of(new Candidate(text, text, new TaskRules.Match(text, ""), 0));
        }
        return null;
    }

    private static boolean periodRequest(ActionPart part) {
        return part.owner == Responsibility.RECIPIENT && SuggestionPolicy.namesPeriod(part.text)
                && CONCRETE.matcher(part.text).find() && !OTHER_OWNER.matcher(part.text).find()
                && !part.text.matches(".*(?:我来|我去|我自己|改由|由他|由她|让他|让她|别去|别发|别交|别拿).*");
    }

    record Candidate(String original, String text, TaskRules.Match match, long reference) {}

    static List<Candidate> candidates(MonitoringRules.Channel channel, String body, Reading reading) {
        if (reading.outcome() == Outcome.SKIP) return List.of();
        String original = body;
        body = TaskRules.assignmentText(body, false);
        List<String> parts = TaskRules.independentlyScheduledTasks(body);
        if (reading.outcome() == Outcome.CREATE && parts.size() == 1) {
            var match = new TaskRules.Match(reading.body(), reading.timing());
            return List.of(new Candidate(original, reading.body(), match, reading.reference()));
        }
        var result = new ArrayList<Candidate>();
        if (channel.kind() == RecipientRules.Context.PRIVATE) {
            for (String part : parts) addCandidate(result, parts.size() == 1 ? original : part, channel.route(part));
        } else {
            List<RecipientRules.Decision> decisions = channel.routes(body);
            for (int i = 0; i < decisions.size(); i++) {
                var decision = decisions.get(i);
                addCandidate(result, i == 0 ? original : decision.text(), decision);
            }
        }
        return result;
    }

    private static void addCandidate(List<Candidate> result, String original, RecipientRules.Decision decision) {
        if (decision.action() != RecipientRules.Action.AUTO) return;
        TaskRules.Match match = TaskRules.notificationTask(decision.text());
        if (match != null) result.add(new Candidate(original, decision.text(), match, 0));
    }

    private static String time(String text) {
        Matcher match = LATER.matcher(text);
        if (!match.find()) return "";
        String when = match.group();
        Matcher bound = CLOCK_BOUND.matcher(text.substring(match.end()));
        if (when.equals("明天") && text.contains("开工前") && bound.find()) return when + "上午" + bound.group(1);
        return when;
    }
}
