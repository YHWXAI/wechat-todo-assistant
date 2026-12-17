package com.wechattodo.assistant;

import android.app.Notification;
import android.app.Notification.MessagingStyle.Message;
import android.app.Person;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.stream.Collectors;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.wechattodo.assistant.MonitoringRules.App;
import com.wechattodo.assistant.MonitoringRules.Channel;

public final class WeChatListener extends NotificationListenerService {
    static final String STATUS_CHANGED="com.wechattodo.assistant.LISTENER_STATUS";
    private static volatile WeChatListener active;
    static boolean connected(){return active!=null;}

    private static long retryAfter;
    static synchronized void reconnect(android.content.Context c){
        long now=android.os.SystemClock.elapsedRealtime();
        if(connected() || now<retryAfter || !PermissionGuide.listenerGranted(c))return;
        retryAfter=now+60_000;
        try { requestRebind(new android.content.ComponentName(c,WeChatListener.class)); }
        catch(SecurityException ignored){ /* Permission changed during the check. */ }
    }

    private void updateConnection(boolean connected){
        if(!connected&&active!=this)return;
        active=connected?this:null;
        sendBroadcast(new android.content.Intent(STATUS_CHANGED).setPackage(getPackageName()));
    }

    @Override public void onListenerConnected(){
        super.onListenerConnected();
        updateConnection(true);
    }

    @Override public void onDestroy(){
        updateConnection(false);
        super.onDestroy();
    }

    static final String WECHAT = App.WECHAT.packageName;
    private static final long RECENT_MESSAGE = 5 * 60_000L;
    private static final Pattern WECHAT_COUNT_PREFIX = Pattern.compile(
            "^[\\[［][0-9０-９]{1,5}\\s*条(?:消息)?[\\]］]\\s*([^:：\\r\\n]{1,120})[:：]\\s*");
    private static final Pattern DINGTALK_COUNT_PREFIX = Pattern.compile(
            "^[\\[［][0-9０-９]{1,5}\\s*条(?:消息)?[\\]］]\\s*");
    private static final Pattern DINGTALK_SENDER_PREFIX = Pattern.compile("^([^:：\\r\\n]{1,120})[:：]\\s*");
    private static final Pattern DINGTALK_AFFILIATION = Pattern.compile(
            "\\([^()群]{0,45}(?:公司|部门|学校|年级|班级|家长|组织|员工)[^()群]{0,30}\\)");
    private static final Pattern LEADING_QUESTION = Pattern.compile("^[^。！!？?；;\\r\\n]+[？?]\\s*");

    private final NotificationHistory observed = new NotificationHistory();
    private final WeChatPreviewHistory previews = new WeChatPreviewHistory();
    private NotificationIntent intent;

    @Override
    public void onCreate() {
        super.onCreate();
        Suggestions.prune(this);
        try {
            intent = new NotificationIntent(new NotificationFrameModel(
                    getResources().openRawResource(R.raw.notification_frames)), new AssignmentModel(
                    getResources().openRawResource(R.raw.assignment_weights)));
        } catch (IOException e) {
            throw new IllegalStateException("Cannot load the bundled notification frame model", e);
        }
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification notification) {
        observed.forget(notification.getKey());
        previews.forget(notification.getKey());
    }

    @Override
    public void onListenerDisconnected() {
        updateConnection(false);
        observed.clear();
        previews.clear();
        super.onListenerDisconnected();
        reconnect(this);
    }

    @Override
    public void onNotificationPosted(StatusBarNotification posted) {
        if(posted!=null && Utilities.capture(this,posted))return;
        App app = posted == null ? null : App.fromPackage(posted.getPackageName());
        if (app == null) {
            return;
        }
        MonitoringSettings settings = new MonitoringSettings(this);
        Notification notification = posted.getNotification();
        Bundle extras = notification.extras;
        if (extras == null) {
            observed.forget(posted.getKey());
            previews.forget(posted.getKey());
            return;
        }
        boolean summary = (notification.flags & Notification.FLAG_GROUP_SUMMARY) != 0;
        String title = text(extras.getCharSequence(Notification.EXTRA_TITLE), 120);
        if (app == App.DINGTALK && isDingTalkAppTitle(title)) {
            title = text(extras.getCharSequence(Notification.EXTRA_TITLE_BIG), 120);
            if (isDingTalkAppTitle(title)) title = "";
        }
        List<Message> messages = Message.getMessagesFromBundleArray(
                extras.getParcelableArray(Notification.EXTRA_MESSAGES, Bundle.class));
        String conversation = text(extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE), 120);
        var configured = settings.conversations(app);
        boolean affiliation = app == App.DINGTALK && hasAffiliation(conversation, title)
                && MonitoringRules.notification(configured, conversation, title, null).kind() == RecipientRules.Context.PRIVATE;
        Boolean group = groupEvidence(app, extras, messages, conversation, title, affiliation);
        boolean dingTalkPrivate = app == App.DINGTALK && Boolean.FALSE.equals(group);
        Channel channel = MonitoringRules.notification(configured,
                dingTalkPrivate && !title.isEmpty() ? "" : conversation, title, group);
        boolean singleContactSummary = summary && !messages.isEmpty() && Boolean.FALSE.equals(group)
                && allFromContact(messages, channel.title())
                && (dingTalkPrivate || extras.containsKey(Notification.EXTRA_IS_GROUP_CONVERSATION));
        boolean changed = false;
        if (summary || messages.isEmpty()) observed.forget(posted.getKey());
        String raw = text(extras.getCharSequence(Notification.EXTRA_TEXT), 2000);
        String big = text(extras.getCharSequence(Notification.EXTRA_BIG_TEXT), 2000);
        boolean singlePreview = app == App.WECHAT && !summary && messages.isEmpty()
                && !title.isEmpty() && !title.equals(app.label) && !raw.isEmpty()
                && (big.isEmpty() || big.equals(raw)) && extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES) == null;
        if (!singlePreview) previews.forget(posted.getKey());
        if (singlePreview) {
            Channel previewChannel = channel;
            boolean knownGroup = previewChannel.kind() == RecipientRules.Context.GROUP;
            var line = WeChatPreviewHistory.Line.parse(raw, knownGroup);
            // In group previews the header names the chat and the body prefix names its speaker.
            if (!knownGroup && group == null && !line.sender().isEmpty()
                    && !line.sender().equals(MonitoringRules.normalize(title))) {
                previewChannel = MonitoringRules.notification(configured, conversation, title, true);
                knownGroup = true;
            }
            String sender = line.sender().isEmpty() && !knownGroup ? previewChannel.title() : line.sender();
            var prior = previews.before(posted.getKey(), previewChannel.title(), knownGroup, line, posted.getPostTime());
            String source = knownGroup && !sender.isEmpty() ? previewChannel.title() + " · " + sender : previewChannel.title();
            changed = capture(app, previewChannel, source, sender, line.body(), posted.getPostTime(), 0, prior);
        } else if (summary && !singleContactSummary) {
            if ((app == App.WECHAT || app == App.DINGTALK) && channel.kind() == RecipientRules.Context.PRIVATE) {
                changed = captureExpandedText(app, channel, extras, posted.getPostTime(), true,
                        dingTalkPrivate && !title.isEmpty());
            }
        } else if (!messages.isEmpty()) {
            Person self = extras.getParcelable(Notification.EXTRA_MESSAGING_PERSON, Person.class);
            var historic = summary ? List.<Message>of() : Message.getMessagesFromBundleArray(
                    extras.getParcelableArray(Notification.EXTRA_HISTORIC_MESSAGES, Bundle.class));
            String thread = channel.title().isEmpty() && notification.getShortcutId() == null ? ""
                    : channel.kind() + "\n" + channel.title() + "\n" + notification.getShortcutId();
            var histories = observed.before(summary ? "" : posted.getKey(), thread,
                    historic.stream().map(m -> turn(app, channel, m, self)).collect(Collectors.toList()),
                    messages.stream().map(m -> turn(app, channel, m, self)).collect(Collectors.toList()), posted.getPostTime(),
                    historySource(app, summary, notification.getShortcutId(), messages));
            for (int i = 0; i < messages.size(); i++) {
                Message m = messages.get(i);
                if (isOwnMessage(m, self)) continue;
                changed |= captureMessage(app, channel, m, posted.getPostTime(), histories.get(i));
            }
            if (!summary && channel.kind() == RecipientRules.Context.PRIVATE
                    && allFromContact(messages, channel.title())
                    && messages.stream().allMatch(message -> isStale(message, posted.getPostTime()))) {
                changed |= captureFreshPreview(app, channel, extras, messages, posted.getPostTime());
            }
        } else if (channel.kind() == RecipientRules.Context.PRIVATE
                && (app == App.WECHAT || app == App.DINGTALK
                || (!channel.title().isEmpty() && !channel.title().equalsIgnoreCase(app.label)))) {
            changed = captureExpandedText(app, channel, extras, posted.getPostTime(), false, false);
        } else {
            String body = text(extras.getCharSequence(Notification.EXTRA_TEXT), 2000);
            if (body.isEmpty()) {
                body = text(extras.getCharSequence(Notification.EXTRA_BIG_TEXT), 2000);
            }
            String sender = channel.kind() == RecipientRules.Context.PRIVATE && !channel.title().isEmpty()
                    ? channel.title() : null;
            changed = capture(app, channel, channel.title(), sender, stripNotificationCount(app, body), posted.getPostTime(), 0);
        }
        if (changed) {
            Reminders.scheduleNext(this);
            TaskStore.signalChange(this);
        }
    }

    private static boolean isDingTalkAppTitle(String title) {
        return title.isEmpty() || title.equals(App.DINGTALK.label) || title.equalsIgnoreCase("DingTalk");
    }

    private boolean captureExpandedText(App app, Channel channel, Bundle extras, long postTime,
                                        boolean summary, boolean confirmedPrivate) {
        String title = channel.title();
        Pattern senderPrefix = app == App.WECHAT ? WECHAT_COUNT_PREFIX
                : app == App.DINGTALK ? DINGTALK_SENDER_PREFIX : null;
        Set<String> bodies = new LinkedHashSet<>();
        CharSequence[] lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
        if (lines != null) {
            for (CharSequence line : lines) {
                String raw = stripNotificationCount(app, text(line, 2000));
                if (raw.isEmpty()) continue;
                String body = stripSenderPrefix(senderPrefix, raw, title);
                // Without a private-chat flag, a summary must identify the same contact on every line.
                if (summary && !confirmedPrivate && body.equals(raw)) return false;
                if (!body.isEmpty()) bodies.add(body);
            }
        }
        if (summary && app == App.DINGTALK && bodies.isEmpty()) {
            String raw = stripNotificationCount(app, text(extras.getCharSequence(Notification.EXTRA_BIG_TEXT), 2000));
            if (raw.isEmpty()) raw = stripNotificationCount(app, text(extras.getCharSequence(Notification.EXTRA_TEXT), 2000));
            String body = stripSenderPrefix(senderPrefix, raw, title);
            if ((confirmedPrivate || !body.equals(raw)) && !body.isEmpty() && raw.lines().count() == 1) bodies.add(body);
        } else if (!summary) {
            String preview = stripSenderPrefix(senderPrefix,
                    stripNotificationCount(app, text(extras.getCharSequence(Notification.EXTRA_TEXT), 2000)), title);
            if (bodies.isEmpty()) {
                String expanded = stripSenderPrefix(senderPrefix,
                        stripNotificationCount(app, text(extras.getCharSequence(Notification.EXTRA_BIG_TEXT), 2000)), title);
                String body = expanded.isEmpty() ? preview : expanded;
                if (!body.isEmpty()) bodies.add(body);
            } else if (!preview.isEmpty()
                    && bodies.stream().noneMatch(body -> body.contains(preview) || preview.contains(body))) {
                bodies.add(preview);
            }
        }
        boolean changed = false;
        String sender = title.isEmpty() ? null : title;
        for (String body : bodies) {
            changed |= capture(app, channel, title, sender, body, postTime, 0);
        }
        return changed;
    }

    private static String stripNotificationCount(App app, String body) {
        return app == App.DINGTALK ? DINGTALK_COUNT_PREFIX.matcher(body).replaceFirst("") : body;
    }

    private static String stripSenderPrefix(Pattern pattern, String body, String title) {
        if (pattern == null) return body;
        Matcher prefix = pattern.matcher(body);
        return !title.isEmpty() && prefix.find() && title.equals(MonitoringRules.normalize(prefix.group(1)))
                ? body.substring(prefix.end()) : body;
    }

    private static String removeLeadingQuestions(String body, TaskRules.Match task) {
        String suffix = body;
        Matcher question = LEADING_QUESTION.matcher(suffix);
        while (question.find()) {
            suffix = suffix.substring(question.end());
            question.reset(suffix);
        }
        if (suffix.matches("^(?:不对|说错了|改(?:到|成|为)|我说岔了)[\\s,，。].*")) return body;
        return !suffix.equals(body) && task.equals(TaskRules.notificationTask(suffix)) ? suffix : body;
    }

    private static boolean hasAffiliation(String conversation, String title) {
        String contact = MonitoringRules.normalize(title);
        String name = MonitoringRules.normalize(conversation);
        return !contact.isEmpty() && name.startsWith(contact)
                && DINGTALK_AFFILIATION.matcher(name.substring(contact.length()).strip()).matches();
    }

    private static boolean allFromContact(List<Message> messages, String contact) {
        return !contact.isEmpty() && messages.stream().allMatch(message -> {
            Person person = message.getSenderPerson();
            return person != null && contact.equals(MonitoringRules.normalize(text(person.getName(), 120)));
        });
    }

    private static Boolean groupEvidence(App app, Bundle extras, List<Message> messages, String conversation,
                                         String title, boolean affiliation) {
        if (extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION)) return true;
        if (affiliation && !messages.isEmpty() && allFromContact(messages, MonitoringRules.normalize(title))) return false;
        boolean hasGroupFlag = extras.containsKey(Notification.EXTRA_IS_GROUP_CONVERSATION);
        boolean dingTalkPrivate = app == App.DINGTALK && hasGroupFlag;
        String expected = MonitoringRules.normalize(conversation.isEmpty() ? title : conversation);
        String firstSender = "";
        for (Message message : messages) {
            Person person = message.getSenderPerson();
            String sender = person == null ? "" : MonitoringRules.normalize(text(person.getName(), 120));
            if (sender.isEmpty()) continue;
            if ((!dingTalkPrivate && (!conversation.isEmpty() || app == App.WECHAT && !title.isEmpty() && !hasGroupFlag) && !expected.equals(sender))
                    || (!firstSender.isEmpty() && !firstSender.equals(sender))) return true;
            firstSender = sender;
        }
        return dingTalkPrivate || (hasGroupFlag && !firstSender.isEmpty() && expected.equals(firstSender)) ? Boolean.FALSE : null;
    }

    private static NotificationHistory.Source historySource(App app, boolean summary, String shortcut, List<Message> messages) {
        if (app != App.WECHAT || summary) return NotificationHistory.Source.STANDARD;
        if (shortcut == null || shortcut.isBlank()) return NotificationHistory.Source.WECHAT;
        for (Message message : messages) {
            if (personId(message.getSenderPerson()).isEmpty()) return NotificationHistory.Source.WECHAT;
        }
        return NotificationHistory.Source.IDENTIFIED_WECHAT;
    }

    private static String personId(Person person) {
        if (person == null) return "";
        if (person.getKey() != null && !person.getKey().isBlank()) return "key:" + person.getKey();
        if (person.getUri() != null && !person.getUri().isBlank()) return "uri:" + person.getUri();
        return "";
    }

    private static boolean isOwnMessage(Message message, Person self) {
        Person sender = message.getSenderPerson();
        return sender == null || (self != null && (sender.equals(self)
                || (sender.getKey() != null && !sender.getKey().isBlank() && sender.getKey().equals(self.getKey()))
                || (sender.getUri() != null && !sender.getUri().isBlank() && sender.getUri().equals(self.getUri()))));
    }

    private static NotificationHistory.Turn turn(App app, Channel channel, Message m, Person self) {
        String speaker = "";
        if (!isOwnMessage(m, self)) {
            Person sender = m.getSenderPerson();
            speaker = personId(sender);
            if (speaker.isEmpty() && channel.kind() == RecipientRules.Context.PRIVATE) {
                String name = text(sender.getName(), 120);
                if (!name.isEmpty()) speaker = "name:" + name;
            }
        }
        return new NotificationHistory.Turn(speaker, m.getTimestamp(),
                stripNotificationCount(app, text(m.getText(), 2000)));
    }

    private boolean captureMessage(App app, Channel channel, Message message, long postTime,
                                   List<NotificationHistory.Turn> prior) {
        long timestamp = message.getTimestamp();
        if (isStale(message, postTime)) return false;
        Person person = message.getSenderPerson();
        String sender = person == null ? "" : text(person.getName(), 120);
        if (sender.isEmpty()) {
            return false;
        }
        String source = channel.title().isEmpty() || channel.title().equals(sender)
                ? sender : channel.title() + " · " + sender;
        String body = stripNotificationCount(app, text(message.getText(), 2000));
        long received = timestamp > 0 && timestamp <= postTime ? timestamp : postTime;
        return capture(app, channel, source, sender, body, received, timestamp, prior);
    }

    private static boolean isStale(Message message, long postTime) {
        long timestamp = message.getTimestamp();
        return timestamp > 0 && timestamp < postTime - RECENT_MESSAGE;
    }

    private boolean captureFreshPreview(App app, Channel channel, Bundle extras, List<Message> stale, long postTime) {
        String title = channel.title();
        Pattern prefix = app == App.WECHAT ? WECHAT_COUNT_PREFIX
                : app == App.DINGTALK ? DINGTALK_SENDER_PREFIX : null;
        String preview = stripSenderPrefix(prefix,
                stripNotificationCount(app, text(extras.getCharSequence(Notification.EXTRA_TEXT), 2000)), title);
        if (preview.isEmpty()) return false;
        String normalized = MonitoringRules.normalize(preview);
        for (Message message : stale) {
            String old = MonitoringRules.normalize(stripNotificationCount(app, text(message.getText(), 2000)));
            if (!old.isEmpty() && (old.contains(normalized) || normalized.contains(old))) return false;
        }
        return capture(app, channel, title, title, preview, postTime, 0);
    }

    private boolean capture(App app, Channel channel, String source, String sender, String body,
                            long received, long messageTime) {
        return capture(app, channel, source, sender, body, received, messageTime, List.of());
    }

    private boolean capture(App app, Channel channel, String source, String sender, String body,
                            long received, long messageTime, List<NotificationHistory.Turn> prior) {
        if (app == App.WECHAT && channel.kind() == RecipientRules.Context.PRIVATE
                && WeChatPreviewHistory.foreignSender(body, channel.title())) return false;
        boolean attendanceService = (app == App.WECOM || app == App.DINGTALK)
                && ("打卡".equals(sender) || "考勤打卡".equals(sender) || "考勤".equals(sender));
        String recognitionBody = attendanceService ? TaskRules.assignmentText(body, true) : body;
        boolean changed = false;
        var candidates = intent.recognize(app, channel, recognitionBody, prior);
        for (var item : candidates) {
            String original = !recognitionBody.equals(body) && candidates.size() == 1 ? body : item.original();
            String taskText = item.text();
            if (app == App.WECHAT && channel.kind() == RecipientRules.Context.PRIVATE) {
                String cleaned = removeLeadingQuestions(taskText, item.match());
                if (messageTime == 0 && !cleaned.equals(taskText)) original = cleaned;
                taskText = cleaned;
            }
            long reference = item.reference() > 0 ? item.reference() : received;
            var times = Suggestions.prefs(this);
            var plan = SuggestionPolicy.decide(taskText, item.match(),
                    Instant.ofEpochMilli(reference).atZone(ZoneId.systemDefault()), System.currentTimeMillis(),
                    slot -> Suggestions.time(times,slot), slot -> Suggestions.confirmed(times,slot));
            if (plan.mode() == SuggestionPolicy.Mode.AUTO) {
                changed |= save(app, source, sender, original, taskText, plan.due(), received, messageTime);
            } else if (plan.mode() == SuggestionPolicy.Mode.OFFER) {
                String label = source.isEmpty() ? app.label : app == App.WECHAT ? source : app.label + " · " + source;
                Suggestions.offer(this,label,new TaskStore.Origin(app.packageName,sender),original,taskText,body,received,messageTime,plan);
            }
        }
        return changed;
    }

    private boolean save(App app, String source, String sender, String body, String taskText, Long due,
                         long received, long messageTime) {
        String label = source.isEmpty() ? app.label : app == App.WECHAT ? source : app.label + " · " + source;
        return TaskStore.get(this).add(label, body, taskText, due, messageTime,
                new TaskStore.Origin(app.packageName, sender), received) != null;
    }

    static String text(CharSequence value, int limit) {
        if (value == null) {
            return "";
        }
        String text = value.toString().trim();
        if (text.length() <= limit) {
            return text;
        }
        int end = Character.isHighSurrogate(text.charAt(limit - 1)) ? limit - 1 : limit;
        return text.substring(0, end).trim();
    }
}
