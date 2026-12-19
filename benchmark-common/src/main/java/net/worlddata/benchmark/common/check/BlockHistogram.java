package net.worlddata.benchmark.common.check;

import net.worlddata.benchmark.common.pack.BlockIds;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

public final class BlockHistogram {

    public record Delta(String id, long left, long right) {
        public long difference() {
            return right - left;
        }
    }

    public record Diff(List<Delta> deltas, long leftTotal, long rightTotal) {
        public boolean equal() {
            return deltas.isEmpty();
        }

        public long movedBlocks() {
            long sum = 0L;
            for (Delta delta : deltas) sum += Math.abs(delta.difference());
            return sum / 2L;
        }

        public String describe(int limit) {
            StringBuilder text = new StringBuilder();
            for (int i = 0; i < Math.min(limit, deltas.size()); i++) {
                Delta delta = deltas.get(i);
                if (!text.isEmpty()) text.append("; ");
                text.append(delta.id()).append(" left ").append(delta.left()).append(", right ").append(delta.right());
            }
            if (deltas.size() > limit) text.append("; and ").append(deltas.size() - limit).append(" more ids");
            return text.toString();
        }
    }

    private final Map<String, Long> counts = new TreeMap<>();

    public static BlockHistogram of(BlockNameTable names, long[] indexed) {
        BlockHistogram histogram = new BlockHistogram();
        int limit = Math.min(indexed.length, names.size());
        for (int i = 0; i < limit; i++) histogram.add(names.name(i), indexed[i]);
        return histogram;
    }

    public void add(String id, long amount) {
        if (amount != 0L) counts.merge(id, amount, Long::sum);
    }

    public long count(String id) {
        return counts.getOrDefault(id, 0L);
    }

    public long total() {
        long sum = 0L;
        for (long n : counts.values()) sum += n;
        return sum;
    }

    public int distinct() {
        return counts.size();
    }

    public Set<String> ids() {
        return counts.keySet();
    }

    public boolean isEmpty() {
        return counts.isEmpty();
    }

    public BlockHistogram airMerged() {
        BlockHistogram merged = new BlockHistogram();
        for (Map.Entry<String, Long> entry : counts.entrySet()) merged.add(BlockIds.canonical(entry.getKey()), entry.getValue());
        return merged;
    }

    public Diff diff(BlockHistogram other) {
        List<Delta> deltas = new ArrayList<>();
        Set<String> all = new java.util.TreeSet<>(counts.keySet());
        all.addAll(other.counts.keySet());
        for (String id : all) {
            long left = count(id);
            long right = other.count(id);
            if (left != right) deltas.add(new Delta(id, left, right));
        }
        deltas.sort(Comparator.comparingLong((Delta d) -> Math.abs(d.difference())).reversed().thenComparing(Delta::id));
        return new Diff(List.copyOf(deltas), total(), other.total());
    }

    public List<Map.Entry<String, Long>> top(int limit) {
        List<Map.Entry<String, Long>> ranked = new ArrayList<>(counts.entrySet());
        ranked.sort(Map.Entry.<String, Long>comparingByValue(Comparator.reverseOrder()).thenComparing(Map.Entry.comparingByKey()));
        return ranked.subList(0, Math.min(limit, ranked.size()));
    }

    public String topText(int limit) {
        StringBuilder text = new StringBuilder();
        for (Map.Entry<String, Long> entry : top(limit)) {
            if (!text.isEmpty()) text.append(", ");
            text.append(entry.getKey()).append(' ').append(String.format(Locale.ROOT, "%,d", entry.getValue()));
        }
        return text.toString();
    }

    public long hash() {
        long h = 1125899906842597L;
        for (Map.Entry<String, Long> entry : counts.entrySet()) {
            h = 31L * h + entry.getKey().hashCode();
            h = 31L * h + entry.getValue();
        }
        return h;
    }
}
