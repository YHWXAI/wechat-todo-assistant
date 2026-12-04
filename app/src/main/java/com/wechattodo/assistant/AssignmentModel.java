package com.wechattodo.assistant;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.regex.Pattern;

/** Local binary classifier. Weights belong to character n-grams, not whole labeled messages. */
final class AssignmentModel {
    private static final Pattern OTHER = Pattern.compile("@(?!本人)[^\\s，,。！？!?;；:@]{1,15}");
    private static final Pattern EVERYONE = Pattern.compile("@(?:所有人|全体成员|大家|全员)");
    private static final Pattern SPACE = Pattern.compile("\\s+");
    private final HashMap<String,Float> weights = new HashMap<>();

    AssignmentModel(InputStream stream) throws IOException {
        try (var reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null;) {
                int tab = line.lastIndexOf('\t');
                weights.put(line.substring(0, tab), Float.parseFloat(line.substring(tab + 1)));
            }
        }
    }

    private static String normalize(MonitoringRules.Channel ch, String text) {
        String s = Normalizer.normalize(text, Normalizer.Form.NFKC);
        s = ch.recipients().maskOwnNames(s);
        s = EVERYONE.matcher(s).replaceAll("全员");
        s = OTHER.matcher(s).replaceAll("他人");
        return SPACE.matcher(s.toLowerCase(Locale.ROOT)).replaceAll("");
    }

    private double field(String prefix, String text) {
        if (text.isEmpty()) return 0;
        var seen = new HashSet<String>();
        String bounded = "^" + text + "$";
        double sum = 0;
        for (int length = 2; length <= 4; length++) {
            for (int end = length; end <= bounded.length(); end++) {
                String feature = prefix + bounded.substring(end - length, end);
                Float weight = weights.get(feature);
                if (weight != null && seen.add(feature)) sum += weight;
            }
        }
        return sum;
    }

    double logOdds(MonitoringRules.Channel ch, String previous, String message) {
        String room = ch.kind() == RecipientRules.Context.GROUP ? "g" : "p";
        String s = normalize(ch,message);
        String p = normalize(ch,previous);
        return weights.getOrDefault(room + (p.isEmpty() ? "False" : "True"), 0f)
                + field("m",s) + field("p",p)
                + field("s",room + ":" + s.substring(0,Math.min(8,s.length())))
                + field("e",s.substring(Math.max(0,s.length()-8)));
    }
}
