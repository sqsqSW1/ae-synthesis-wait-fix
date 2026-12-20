package dev.aewindow;

/** Time is shared by every job on a server thread. Vanilla/CGSE work never waits on us. */
public final class TickBudget {
    private static final ThreadLocal<TickBudget> LOCAL = ThreadLocal.withInitial(TickBudget::new);
    private long start, spent, smooth, interval;
    private boolean inTick;
    private long fallbackTick = Long.MIN_VALUE;

    public static void start(long now) {
        TickBudget b = LOCAL.get();
        if (b.start != 0 && now > b.start) {
            long gap = now - b.start;
            b.interval = b.interval == 0 ? gap : b.interval + (gap - b.interval) / 16;
        }
        b.start = now;
        b.spent = 0;
        b.inTick = true;
    }
    public static void end(long now) {
        TickBudget b = LOCAL.get();
        if (!b.inTick) return;
        b.inTick = false;
        long duration = Math.max(0, Math.min(500_000_000L, now - b.start));
        b.smooth = b.smooth == 0 ? duration : b.smooth + (duration - b.smooth) / 8;
    }
    public static void reset() { LOCAL.remove(); }
    public static TickBudget current(long tick) {
        TickBudget b = LOCAL.get();
        if (!b.inTick && b.fallbackTick != tick) {
            b.fallbackTick = tick;
            b.spent = 0;
        }
        return b;
    }
    public long remaining(long now, Settings settings) {
        if (inTick && now - start >= 47_000_000L) return 0;
        int divisor = smooth >= 50_000_000L ? 8 : smooth >= 40_000_000L ? 3 : 1;
        return Math.max(0, settings.serverNanos() / divisor - spent);
    }
    public void charge(long elapsed) { spent += Math.max(0, elapsed); }
    public long tickMicros() { return smooth / 1000L; }
    public long tpsMilli() { return interval > 0 ? Math.min(20_000L, 1_000_000_000_000L / interval) : -1; }
}
