package com.wechattodo.assistant;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;

final class NotificationFrameModel {
    enum Kind { APPOINTMENT, EXAMPLE, LIVE, ORDINARY, UNRESOLVED }
    private final Map<String, float[]> weights = new HashMap<>();
    private final Kind[] labels;
    private final float[] bias;

    NotificationFrameModel(InputStream source) throws IOException {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(source, StandardCharsets.UTF_8))) {
            labels = java.util.Arrays.stream(reader.readLine().split("\t")).map(Kind::valueOf).toArray(Kind[]::new);
            bias = numbers(reader.readLine().split("\t"), 0);
            for (String row; (row = reader.readLine()) != null;) {
                String[] columns = row.split("\t");
                weights.put(columns[0], numbers(columns, 1));
            }
        }
    }

    private float[] numbers(String[] columns, int start) throws IOException {
        if (columns.length != start + labels.length) throw new IOException("Invalid notification frame weights");
        float[] values = new float[labels.length];
        for (int i = 0; i < values.length; i++) values[i] = Float.parseFloat(columns[start + i]);
        return values;
    }

    Kind interpret(String text) {
        if (text.isBlank()) return Kind.ORDINARY;
        String normalized = MonitoringRules.normalize(text).toLowerCase(Locale.ROOT)
                .replaceAll("[\\s，,。！？!?；;：:]+", " ").strip();
        String value = "^" + normalized + "$";
        float[] scores = bias.clone();
        var seen = new HashSet<String>();
        for (int i = 0; i < value.length(); i++) {
            for (int n = 1; n <= 3 && i + n <= value.length(); n++) {
                String gram = value.substring(i, i + n);
                float[] terms = weights.get(gram);
                if (terms == null || !seen.add(gram)) continue;
                for (int k = 0; k < scores.length; k++) scores[k] += terms[k];
            }
        }
        int best = 0;
        for (int i = 1; i < scores.length; i++) if (scores[i] > scores[best]) best = i;
        double total = 0;
        for (float score : scores) total += Math.exp(score - scores[best]);
        return 1 / total >= 0.55 ? labels[best] : Kind.ORDINARY;
    }
}
