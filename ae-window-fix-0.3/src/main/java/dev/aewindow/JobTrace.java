package dev.aewindow;

import java.util.concurrent.atomic.AtomicLong;
import org.cgse.core.GraphJobRuntime;

/** Optional telemetry only. Never captures the plan, inventory, player, or world path. */
public final class JobTrace {
    private static final ThreadLocal<JobTrace> CURRENT = new ThreadLocal<>();
    private static final AtomicLong NEXT = new AtomicLong();
    private static final String SESSION = Long.toUnsignedString(System.nanoTime(),36);
    private final String id = SESSION + "-" + NEXT.incrementAndGet();
    private final boolean restored;
    private JobTrace parent;
    private long start, first, previous, lastPush, lastReport;
    private long duration, dispatchNanos, worstNanos, longestGap, updates, early, partial, retries;
    private long msptSum, tpsSum, samples;
    private int maxQuota;
    private boolean paused;
    private GraphJobRuntime.State lastState;

    public JobTrace(boolean restored) { this.restored = restored; }

    public static String currentId() {
        JobTrace trace = CURRENT.get();
        return trace == null ? "untracked" : trace.id;
    }
    public static void ahead(boolean unfinished) {
        JobTrace trace = CURRENT.get();
        if (trace != null) { trace.early++; if (unfinished) trace.partial++; }
    }
    public static void retried() {
        JobTrace trace = CURRENT.get();
        if (trace != null) trace.retries++;
    }

    public void begin(long tick, int budget, boolean running, boolean suspended) {
        parent = CURRENT.get();
        CURRENT.set(this);
        if (updates == 0) {
            first = tick;
            lastPush = tick;
            start = System.nanoTime();
        }
        if (running) maxQuota = Math.max(maxQuota,budget);
        paused |= suspended;
        previous = System.nanoTime();
    }

    public void record(long tick, int pushed, GraphJobRuntime.State state, long sent, long rejected, long checks,
                       int pending, String reason) {
        if (parent == null) CURRENT.remove(); else CURRENT.set(parent);
        parent = null;
        long now = System.nanoTime();
        long elapsed = Math.max(0,now - previous);
        duration = now - start;
        dispatchNanos += elapsed;
        worstNanos = Math.max(worstNanos,elapsed);
        longestGap = Math.max(longestGap, tick - lastPush);
        if (pushed > 0) lastPush = tick;
        updates++;
        TickBudget budget = TickBudget.current(tick);
        if (budget.tickMicros() > 0 && budget.tpsMilli() > 0) {
            msptSum += budget.tickMicros();
            tpsSum += budget.tpsMilli();
            samples++;
        }
        if (state == lastState && tick - lastReport < 100) return;
        lastState = state;
        lastReport = tick;
        String code = reason == null || reason.isEmpty() ? "-" : reason.split("[^A-Z_]",2)[0];
        System.out.println("[AEWindowJob] id=" + id + " mode=" + (Settings.current.enabled() ? "on" : "off")
                + " state=" + state + " restored=" + restored + " paused=" + paused + " tick=" + tick
                + " ticks=" + (tick-first) + " wall_ms=" + duration/1_000_000 + " max_budget=" + maxQuota
                + " updates=" + updates + " checks=" + checks + " pushes=" + sent + " refused=" + rejected
                + " early=" + early + " partial=" + partial + " retries=" + retries + " pending=" + pending
                + " longest_gap=" + longestGap + " dispatch_us=" + dispatchNanos/1000
                + " peak_us=" + worstNanos/1000 + " mean_tick_us=" + (samples==0 ? -1 : msptSum/samples)
                + " tps_milli=" + (samples==0 ? -1 : tpsSum/samples) + " reason=" + code);
    }
}
