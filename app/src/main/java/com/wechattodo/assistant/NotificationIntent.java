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

    NotificationIntent(NotificationFrameModel model) { this.model = model; }

    private static final Pattern QUOTE = Pattern.compile("“[^”]*”|「[^」]*」|『[^』]*』|\"[^\"\\n]*\"|‘[^’]*’");
    private static final Pattern MENTION = Pattern.compile("@([^@\\s,，。;；:：!?！？、]{1,40})");
    private static final Pattern BREAK = Pattern.compile("[,，。;；!?！？\\n]+");
    private static final Pattern HANDOFF = Pattern.compile("负责|接手|接班|接替|交给|分给|轮到|归你|你来|来办|来做|换你|改由|改派|托给|拜托|托付|轮值|这趟.{0,5}你|安排给");
    private static final Pattern FYI = Pattern.compile("知会|知悉|抄送|过目|旁听|留底|你.{0,5}(?:不用|先走|休息|放假)|等.{0,3}结果|知道就|只管收|给你看");
    private static final Pattern RESET = Pattern.compile("另(?:外|有一件|一件事)|说(?:个)?正事|回到正题|言归正传|正式(?:请|交|安排)|真(?:要|得|有件事)|现实里|(?:排练|演示|举例|试读|台词).{0,5}(?:结束|完了)|不是(?:示范|范本|举例|例子|演习|模拟)");
    private static final Pattern EDIT = Pattern.compile("(?:请|你|帮我|麻烦|记得).{0,24}(?:校对|润色|改写|翻译|剪辑|录制|打印|排版).{0,18}(?:稿|台词|例文|文案|样本|话术)|(?:稿|台词|例文|文案|样本|话术).{0,18}(?:校对|润色|翻译|改写|排版).{0,12}(?:发我|交我|传给)");
    private static final Pattern EXAMPLE = Pattern.compile("举(?:个|一个)?例|打个比方|照读|照念|角色扮演|台词(?:是|如下)|(?:这|下|后)一?(?:条|句|段).{0,12}(?:示例|样本|样稿|演示|例文|话术)|(?:只是|仅作|这是).{0,8}(?:素材|例句|示范|范文|稿子)|(?:模板|讲义|教材|脚本|范文).{0,5}(?:上|里|原句|写着)|我.{0,6}(?:来演|扮演|试读|演示给你)");
    private static final Pattern REFER = Pattern.compile("(?:按|照)(?:着)?(?:我|咱们)?(?:刚才|前面|上面|前边|刚说|原来|刚刚|上条|上一条)|(?:那件|上面那|那一项|那个|老样子|那份).{0,9}(?:办|弄|处理|跟|搞|落实)|(?:处理|弄|搞|落实|跟进|办)(?:一下|好|掉)?(?:上面说的|那个|那项|那件)|(?:那|到时).{0,12}(?:弄好|搞定|弄妥|办妥)|前面说的|照办");
    private static final Pattern UNSET = Pattern.compile("还(?:没|不)(?:有)?(?:决定|确定|清楚|知道|选定|挑|说|定)|没(?:想好|拿准|敲定|说清)|不知(?:道)?(?:具体|究竟|哪)|待定|未定|等.{0,6}另(?:说|通知)");
    private static final Pattern TOPIC = Pattern.compile("(?:要办的(?:那件)?事(?:情)?|说的(?:那件事)?|具体要求|唯一要做的|要做的|要你办的|待处理项)(?:就)?是[:：，, ]?(.{4,100})");
    private static final Pattern ACTION = Pattern.compile("把.{1,32}(?:搬|移|挪|递|摆|抬|推|送|拿|收|取|放|量|测|抄|寄|核|交|签|发|拍|贴|装|拆)|(?:寄|取|领|收|核对|核实|测量|丈量|清点|盘点|结清|搬|移到|挪|送|拍|登记|打印|补交|填写|签收|复印|联系|归还|查清|问清).{1,28}");
    private static final Pattern DELIVERY = Pattern.compile("回执|票据|尺寸|净[宽高]|宽度|长度|高度|间距|直径|读数|编号|押金|报数|拍.{0,12}发我|发我.{0,6}(?:照片|一份)|拍.{0,6}(?:标签|铭牌)|告诉我|测.{0,8}发我|量.{0,12}(?:数|宽|深|厚|长)");
    private static final Pattern MEASURE = Pattern.compile("(?:量|测).{1,24}(?:尺寸|净宽|净高|直径|长宽|宽度|高度|厚度|间距|长度)");
    private static final Pattern PHYSICAL = Pattern.compile("搬|移到|移开|挪|抬|推到|推回|垫|托住|扶|递|摆|举|按住|架到|放到|放进|挂上|靠到|拉住|撑|立起|往.{0,12}(?:推|搬|放|移|靠)|放在");
    private static final Pattern LATER = Pattern.compile("(?:大?后天|明[天早晚晨儿]|今[晚夜]|下(?:下)?周[一二三四五六日天末]?|(?:周|星期|礼拜)[一二三四五六日天末]|月底|下(?:班|回|次)|散场后|收工后|晚点|回头|忙完|闭店后|等.{1,10}(?:结束|到齐|到场)后)(?:(?:上午|早上|下午|晚上|中午|傍晚|午休|放学后|下班后))?(?:[零一二三四五六七八九十两0-9]{1,3}点(?:半|[零一二三四五六七八九十0-9]{1,3}分?)?|[0-9]{1,2}:[0-9]{2})?");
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
    private static final Pattern EXEMPT = Pattern.compile("^(?:[\\s，,:：]*(?:你|这次|这回|先|本次|暂时|就|已经)){0,5}[\\s，,:：]*(?:免(?:交|填|报|签|传|登记)|除外|不(?:用|必|需要|参加|在内)|无须|无需|只(?:管|需)?(?:知悉|知会|看|听))");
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

    private static Reading broadcast(MonitoringRules.Channel channel, String original, String plain) {
        Matcher all = ALL_START.matcher(plain);
        if (!all.find()) return null;
        String rest = plain.substring(all.end());
        Matcher named = MENTION.matcher(rest);
        if (!named.find()) return null;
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
        if (UNSET.matcher(plain).find()) kind = Kind.UNRESOLVED;
        if (RESET.matcher(plain).find() || EDIT.matcher(plain).find()) {
            if (kind == Kind.EXAMPLE) kind = Kind.ORDINARY;
        }
        return new Frame(kind, owner(channel, plain), text, prior.get(i).time());
    }

    private static Reading skip(String why) { return new Reading(Outcome.SKIP, "", "", 0, why); }
    private static Reading keep(String text) { return new Reading(Outcome.STANDALONE, text, "", 0, "本句独立判断"); }

    Reading read(MonitoringRules.Channel channel, String original, List<NotificationHistory.Turn> prior) {
        Reading reading = resolve(channel, original, prior);
        boolean timedByContext = reading.reference() > 0 && TaskRules.hasSchedule(reading.timing());
        if (reading.outcome() != Outcome.SKIP && !timedByContext && TaskRules.isUntimedErrand(original)) {
            return skip("顺路交办没有可用于提醒的时间");
        }
        return reading;
    }

    private Reading resolve(MonitoringRules.Channel channel, String original, List<NotificationHistory.Turn> prior) {
        if (!NotificationHistory.readable(original)) return skip("通知没有完整可读正文");
        if (TaskRevision.statusQuestion(channel, original)) return skip("仅询问原事项是否取消");
        boolean pointer = TaskRevision.pointer(channel, original);
        String plain = QUOTE.matcher(MonitoringRules.normalize(original)).replaceAll(" ");
        Frame frame = frame(channel, prior);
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
        if (!reset && !explicitSelf && group && frame.owner == Owner.OTHER) return skip("前文交给其他人");
        boolean owned = !group || explicitSelf || !reset && frame.owner == Owner.SELF;
        boolean vague = pointer || REFER.matcher(plain).find() && !DELIVERY.matcher(plain).find();
        if (vague) {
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
        if (DISQUALIFY.matcher(plain).find() || UNSET.matcher(plain).find()) return keep(original);
        // An editorial request operates on the document itself. Quoted commands are already masked.
        boolean delegated = REQUEST_RESULT.matcher(plain).find() && !NON_REQUEST.matcher(plain).find();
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

    record Candidate(String original, String text, TaskRules.Match match, long reference) {}

    static List<Candidate> candidates(MonitoringRules.Channel channel, String body, Reading reading) {
        if (reading.outcome() == Outcome.SKIP) return List.of();
        List<String> parts = TaskRules.independentlyScheduledTasks(body);
        if (reading.outcome() == Outcome.CREATE && parts.size() == 1) {
            var match = new TaskRules.Match(reading.body(), reading.timing());
            return List.of(new Candidate(body, reading.body(), match, reading.reference()));
        }
        var result = new ArrayList<Candidate>();
        if (channel.kind() == RecipientRules.Context.PRIVATE) {
            for (String part : parts) addCandidate(result, part, channel.route(part));
        } else {
            List<RecipientRules.Decision> decisions = channel.routes(body);
            for (int i = 0; i < decisions.size(); i++) {
                var decision = decisions.get(i);
                addCandidate(result, i == 0 ? body : decision.text(), decision);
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
        return match.find() ? match.group() : "";
    }
}
