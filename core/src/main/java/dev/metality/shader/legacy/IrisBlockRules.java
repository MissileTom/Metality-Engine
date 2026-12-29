package dev.metality.shader.legacy;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/**
 * The block numbers of {@code block.properties}, matched per block state as Iris does: rules in file order, the first
 * one that fits wins, and tags (%name) only count for states that no named block rule covers.
 */
public final class IrisBlockRules {
    private record Rule(Map<String, String> state, int id) {
        boolean fits(UnaryOperator<String> value) {
            for (var want : state.entrySet()) {
                String has = value.apply(want.getKey());
                if (has != null && !has.equals(want.getValue())) return false; // Iris ignores a property the block lacks
            }
            return true;
        }
    }
    private record TagRule(String tag, Rule rule) {}

    private final Map<String, List<Rule>> blocks = new HashMap<>();
    private final List<TagRule> tags = new ArrayList<>();

    /** @param lines active lines: "block.number = entry entry ..." and "define.name = entry entry ..." */
    IrisBlockRules(Iterable<String> lines) {
        Map<String, String> defines = new HashMap<>();
        for (String line : lines) {
            String text = line.trim();
            int eq = text.indexOf('=');
            if (eq < 0) continue;
            String key = text.substring(0, eq).trim(), entries = text.substring(eq + 1).trim();
            if (key.startsWith("define.")) defines.put(key.substring(7), entries);
            if (!key.startsWith("block.")) continue;
            int id;
            try {
                id = Integer.parseInt(key.substring(6));
            } catch (NumberFormatException ignored) {
                continue;
            }
            for (String entry : entries.split("\\s+"))
                for (String part : defines.getOrDefault(entry, entry).split("\\s+")) if (!part.isEmpty()) add(part, id);
        }
    }

    private void add(String entry, int id) {
        boolean tag = entry.startsWith("%");
        String[] parts = (tag ? entry.substring(1) : entry).split(":");
        boolean named = parts.length > 1 && !parts[1].contains("=");
        String name = named ? parts[0] + ":" + parts[1] : "minecraft:" + parts[0];
        Map<String, String> state = new LinkedHashMap<>();
        for (int i = named ? 2 : 1; i < parts.length; i++) {
            int eq = parts[i].indexOf('=');
            if (eq > 0) state.put(parts[i].substring(0, eq), parts[i].substring(eq + 1));
        }
        Rule rule = new Rule(state, id);
        if (tag) tags.add(new TagRule(name, rule));
        else blocks.computeIfAbsent(name, k -> new ArrayList<>()).add(rule);
    }

    public boolean isEmpty() {
        return blocks.isEmpty() && tags.isEmpty();
    }

    /**
     * @param block full name, such as minecraft:furnace
     * @param value value of a state property, or null when the block has no such property
     * @return the pack's number for this state, or 0 when the pack does not list it
     */
    public int resolve(String block, UnaryOperator<String> value, Predicate<String> inTag) {
        for (Rule rule : blocks.getOrDefault(block, List.of())) if (rule.fits(value)) return rule.id();
        for (TagRule entry : tags) if (inTag.test(entry.tag()) && entry.rule().fits(value)) return entry.rule().id();
        return 0;
    }
}
