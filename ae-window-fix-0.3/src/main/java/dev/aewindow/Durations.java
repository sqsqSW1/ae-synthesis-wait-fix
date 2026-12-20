package dev.aewindow;

import java.util.LinkedHashMap;

/** Output busy-time is a ranking hint only. Keep neither worlds nor recipes here. */
public final class Durations {
    private static final int LIMIT = 512;
    private static final ThreadLocal<LinkedHashMap<Object, Sample>> POOLS =
            ThreadLocal.withInitial(LinkedHashMap::new);
    private record Sample(long mean, int count) {}

    public static void observe(Object output, long duration) {
        if (duration <= 0 || duration > 72000) return;
        var values = POOLS.get();
        Sample old = values.remove(output);
        if (values.size() >= LIMIT) values.remove(values.keySet().iterator().next());
        int count = old == null ? 1 : Math.min(4, old.count + 1);
        long mean = old == null ? duration : old.mean + (duration - old.mean) / count;
        values.put(output, new Sample(mean, count));
    }
    public static long score(Object output) {
        Sample s = POOLS.get().get(output);
        return s == null || s.count < 2 ? 0 : s.mean;
    }
    public static void reset() { POOLS.remove(); }
}
