package dev.metality.mc263.bench;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** The text file a player sends back. Only named fields go in, and anything that looks personal is withheld. */
final class CheckReport {
    private final Map<String, String> fields = new LinkedHashMap<>();

    void put(String name, Object value) {
        String text = String.valueOf(value).replaceAll("\\s+", " ").trim();
        String user = System.getProperty("user.name", "");
        boolean personal = text.contains("/") || text.contains("\\") || text.contains("@")
                || text.matches(".*\\d{1,3}(\\.\\d{1,3}){3}.*")
                || (user.length() > 2 && text.toLowerCase(Locale.ROOT).contains(user.toLowerCase(Locale.ROOT)));
        fields.put(name, personal ? "withheld" : text);
    }

    String text(List<Phase> phases) {
        StringBuilder out = new StringBuilder("Metality check. No names, worlds, positions, chat or addresses are recorded.\n\n");
        fields.forEach((name, value) -> out.append(name).append('=').append(value).append('\n'));
        if (!phases.isEmpty()) out.append('\n');
        phases.forEach(phase -> out.append(phase.summary()).append('\n'));
        return out.toString();
    }

    /** Time from the start of one frame to the start of the next. */
    static final class Phase {
        private final String name;
        private long[] frames = new long[4096];
        private int count;

        Phase(String name) {
            this.name = name;
        }

        void add(long nanos) {
            if (count == frames.length) frames = Arrays.copyOf(frames, count * 2);
            frames[count++] = nanos;
        }

        String summary() {
            if (count == 0) return name + ": no frames measured";
            long[] sorted = Arrays.copyOf(frames, count);
            Arrays.sort(sorted);
            double seconds = Arrays.stream(sorted).sum() / 1e9;
            return String.format(Locale.ROOT,
                    "%s: frames=%d seconds=%.1f averageFps=%.1f p50ms=%.2f p95ms=%.2f p99ms=%.2f slowestMs=%.2f over33ms=%d over50ms=%d",
                    name, count, seconds, count / seconds, ms(sorted, 50), ms(sorted, 95), ms(sorted, 99),
                    sorted[count - 1] / 1e6, Arrays.stream(sorted).filter(n -> n > 33_333_333L).count(),
                    Arrays.stream(sorted).filter(n -> n > 50_000_000L).count());
        }

        private static double ms(long[] sorted, int percent) {
            return sorted[(int) Math.ceil(sorted.length * percent / 100.0) - 1] / 1e6;
        }
    }
}
