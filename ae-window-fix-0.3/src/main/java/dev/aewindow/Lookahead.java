package dev.aewindow;

import dev.aewindow.mixin.GroupAccess;
import dev.aewindow.mixin.OrderedAccess;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ToLongFunction;
import org.cgse.core.GraphRecipe;
import org.cgse.core.PlanStep;

/**
 * One scan cursor per scheduler, discarded on replan/reload. Only the engine owns work.
 * A sweep can span ticks. Each eligible node is offered at most once in that sweep.
 */
public final class Lookahead {
    private static final int SAMPLE = 8;
    private static final int RANK_WIDTH = 32;
    private final List<PlanStep.Batch> leaves;
    private final Map<String, GraphRecipe<Object>> recipes;
    private final Map<Integer, ?> ordered, groups;
    private final Set<Object> seeds;
    private final ArrayList<Prefix.Choice> candidates = new ArrayList<>(SAMPLE);
    // An index may pass into the native window before its retry is due.
    // Retire stale entries incrementally. Never rescan an entire large map per tick.
    private final Map<Integer, Long> due = new LinkedHashMap<>();
    private Prefix prefix;
    private int origin = -1, boundary, next, end, cold;
    private long tick = Long.MIN_VALUE, waitUntil = Long.MIN_VALUE, nanos;
    private int work;
    private boolean productive, changed, stopped;
    private long inspected, grants, accepted, partial, retried, spent, lastSummary = Long.MIN_VALUE;
    private int traceLeft = 16;
    public int selected = -1;
    public long allowance;

    public Lookahead(List<PlanStep.Batch> leaves, Map<String, GraphRecipe<Object>> recipes,
                     Map<Integer, ?> ordered, Map<Integer, ?> groups, Set<Object> seeds) {
        this.leaves = leaves;
        this.recipes = recipes;
        this.ordered = ordered;
        this.groups = groups;
        this.seeds = seeds;
    }

    public void wake() {
        changed = true;
        waitUntil = Long.MIN_VALUE;
        cold = 0;
    }

    private void begin(int head, int closed, Settings settings) {
        var retries = due.entrySet().iterator();
        for (int i = 0; i < 16 && retries.hasNext(); i++) {
            var entry = retries.next();
            if (entry.getKey() < closed || entry.getValue() <= tick) retries.remove();
        }
        origin = next = head;
        boundary = closed;
        end = head + Math.min(leaves.size() - head, settings.maxDistance());
        prefix = new Prefix(seeds);
        candidates.clear();
        productive = changed = false;
    }

    private void finish() {
        // A changed inventory gets another sweep on the next service update.
        long delay = productive || changed ? 1 : Math.min(20, 2L << cold);
        if (!productive && !changed && cold < 4) cold++;
        waitUntil = tick + delay;
        prefix = null;
    }

    public Prefix.Choice select(long time, int head, int closed, ToLongFunction<Object> held) {
        Settings settings = Settings.current;
        if (stopped || !settings.enabled() || selected >= 0 || head >= closed || held == null) return null;
        if (time != tick) {
            if (time < tick) { due.clear(); wake(); }
            tick = time;
            work = 0;
            nanos = 0;
        }
        if (head != origin || closed != boundary) wake();
        if (time < waitUntil || work >= settings.nodesPerTick() || nanos >= settings.jobNanos()) return null;
        long start = System.nanoTime();
        TickBudget shared = TickBudget.current(time);
        long slice = Math.min(settings.jobNanos() - nanos, shared.remaining(start, settings));
        if (slice <= 0) return null;
        try {
            if (prefix == null || head != origin || closed != boundary) begin(head, closed, settings);
            if (boundary >= end) { finish(); return null; }
            while (true) {
                if (candidates.isEmpty()) {
                    int examined = 0;
                    while (next < end && candidates.size() < SAMPLE && work < settings.nodesPerTick()) {
                        if (examined > 0 && (examined >= RANK_WIDTH && !candidates.isEmpty()
                                || System.nanoTime() - start >= slice)) break;
                        int i = next++;
                        work++;
                        inspected++;
                        examined++;
                        if (!inspect(i, held, settings)) { next = end; break; }
                    }
                }
                if (candidates.isEmpty()) {
                    if (next >= end) finish();
                    return null;
                }
                // Stable ties and a finite sample prevent a long job starving FIFO candidates.
                int best = 0;
                for (int i = 1; i < candidates.size(); i++) {
                    if (candidates.get(i).score() > candidates.get(best).score()) best = i;
                }
                Prefix.Choice grant = candidates.remove(best);
                if (grant.index() < closed || leaves.get(grant.index()) != grant.batch()) continue;
                long safe = grant.affordable(held);
                if (safe > 0) {
                    selected = grant.index();
                    allowance = safe;
                    grants++;
                    return grant;
                }
                if (System.nanoTime() - start >= slice) return null;
            }
        } catch (RuntimeException failure) {
            // No queue or balance has been touched at this point.
            stopped = true;
            System.err.println("[AEWindow] lookahead disabled for this job: " + failure);
            return null;
        } finally {
            long cost = System.nanoTime() - start;
            shared.charge(cost);
            nanos += cost;
            spent += cost;
            if (settings.trace() && (lastSummary == Long.MIN_VALUE || time - lastSummary >= 100)) {
                lastSummary = time;
                traceLeft = 16;
                System.out.println("[AEWindow] job=" + id() + " tick=" + time + " head=" + head +
                    " next=" + next + " inspected=" + inspected + " grants=" + grants +
                    " accepted=" + accepted + " partial=" + partial + " retries=" + retried +
                    " scan_us=" + spent / 1000);
            }
        }
    }

    private boolean inspect(int i, ToLongFunction<Object> held, Settings settings) {
        PlanStep.Batch batch = leaves.get(i);
        if (batch.runs() <= 0) return true;
        Object group = groups.get(i);
        if (group != null) return prefix.protect(((GroupAccess) group).aewindow$keys());
        Object region = ordered.get(i);
        if (region != null) {
            PlanStep original = ((OrderedAccess) region).aewindow$original();
            if (!(original instanceof PlanStep.Batch)) return prefix.protect(original, recipes);
        }
        GraphRecipe<Object> recipe = recipes.get(batch.recipe());
        if (!prefix.bounded(recipe)) return false;
        if (i >= boundary && due.getOrDefault(i, Long.MIN_VALUE) <= tick) {
            due.remove(i);
            Prefix.Choice grant = prefix.check(i, batch, recipe, held, settings.preferLong());
            if (grant != null) candidates.add(grant);
        }
        // Include even skipped, busy, unselected and partially affordable leaves.
        prefix.include(recipe, batch.runs());
        return true;
    }

    public void success(long runs) {
        accepted++;
        if (Settings.current.trace()) JobTrace.ahead(leaves.get(selected).runs() != 0);
        if (leaves.get(selected).runs() != 0) partial++;
        trace("ACCEPTED", runs);
        productive = true;
        cold = 0;
        selected = -1;
        allowance = 0;
    }

    public void retry(long earliest) {
        if (Settings.current.trace()) JobTrace.retried();
        if (due.size() >= Settings.current.maxDistance() && !due.isEmpty()) {
            due.remove(due.keySet().iterator().next());
        }
        due.put(selected, Math.max(tick + 1, earliest));
        trace("RETRY", 0);
        retried++;
        selected = -1;
        allowance = 0;
    }

    private String id() { return JobTrace.currentId(); }
    private void trace(String result, long runs) {
        if (!Settings.current.trace() || traceLeft-- <= 0) return;
        String recipe = leaves.get(selected).recipe();
        if (recipe.length() > 120) recipe = recipe.substring(0, 120);
        System.out.println("[AEWindow] job=" + id() + " tick=" + tick + " head=" + origin +
                " index=" + selected + " recipe=" + recipe.replace('\n',' ').replace('\r',' ') +
                " limit=" + allowance + " runs=" + runs + " result=" + result);
    }
}
