package org.cgse.core;

import java.util.*;
import org.cgse.core.GraphJobRuntime.Backend;
import org.cgse.core.GraphJobRuntime.Outcome;
import org.cgse.core.GraphJobRuntime.State;
import org.cgse.core.GraphRecipe.Slot;

/** An independent machine ledger, synchronous or delayed. No game or world files. */
final class Fixture implements GraphJobRuntime.Adapter<String> {
    record Push(String id, long tick, long count) {}
    record Delivery(long tick, String key, long amount) {}
    final List<Push> pushes = new ArrayList<>();
    final Map<String, Long> initial = new HashMap<>(), paid = new HashMap<>(), received = new HashMap<>(),
            refunds = new HashMap<>(), delivered = new HashMap<>(), committed = new HashMap<>(),
            delay = new HashMap<>(), cap = new HashMap<>(), busyUntil = new HashMap<>();
    final Map<String, Integer> refusals = new HashMap<>(), preflights = new HashMap<>();
    final PriorityQueue<Delivery> events = new PriorityQueue<>(Comparator.comparingLong(Delivery::tick));
    GraphJobRuntime<String> job;
    GraphJobRuntime.Snapshot<String> during;
    long tick;
    boolean stallInCapacity, captureHandoff, uncertain, thrown, cancelInPush, reenter;
    String variableReturn;
    int pushesThisTick, rejectedTotal;

    Fixture(GraphPlan<String> plan, Map<String, Long> waiting) { this(plan, waiting, Backend.JIT_GRAPH); }

    Fixture(GraphPlan<String> plan, Map<String, Long> waiting, Backend backend) {
        initial.putAll(plan.initial());
        waiting.forEach((k, n) -> add(initial, k, -n));
        job = new GraphJobRuntime<>(plan, initial, waiting, Map.of(), backend);
        job.intelligentScheduling(true);
    }

    static void require(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }
    static void add(Map<String,Long> map, String key, long n) {
        long result = Math.addExact(map.getOrDefault(key, 0L), n);
        require(result >= 0, "negative " + key);
        if (result == 0) map.remove(key); else map.put(key, result);
    }

    void reload() {
        var snapshot = job.snapshot();
        var before = job.committedRuns();
        job = new GraphJobRuntime<>(snapshot);
        job.intelligentScheduling(true);
        require(job.committedRuns().equals(before), "reload changed counts");
        require(job.expected().equals(snapshot.expected()) && job.owned().equals(snapshot.owned()), "reload changed stock");
    }

    void receive(String key, long n) {
        long accepted = job.accept(key, n, false);
        require(accepted == n, "unexpected return " + key + " " + accepted + "/" + n + " " + job.reason());
        add(received, key, n);
    }

    void step(long time, int budget) {
        tick = time;
        dev.aewindow.TickBudget.reset(); // one fixture per synthetic server
        while (!events.isEmpty() && events.peek().tick <= time) {
            Delivery d = events.remove();
            receive(d.key, d.amount);
        }
        pushesThisTick = 0;
        int count = job.tick(this, time, budget, () -> 0L);
        require(count == pushesThisTick && count <= budget, "native dispatch budget");
        if (job.state() != State.NEEDS_ATTENTION) ledger();
    }

    void through(long begin, long end, int budget) {
        for (long t = begin; t < end && !job.finished(); t += 4) step(t, budget);
    }

    void ledger() {
        Map<String,Long> all = new HashMap<>(initial);
        received.forEach((k,v) -> add(all,k,v));
        paid.forEach((k,v) -> add(all,k,-v));
        refunds.forEach((k,v) -> add(all,k,-v));
        delivered.forEach((k,v) -> add(all,k,-v));
        require(all.equals(job.owned()), "physical stock mismatch " + all + " vs " + job.owned());
        require(job.committedRuns().equals(committed), "provider/engine commits disagree");
        if (job.state() == State.RUNNING) {
            for (var entry : committed.entrySet())
                require(entry.getValue() <= job.plan().patternTimes().get(entry.getKey()), "over-dispatch");
        }
    }

    void completed() {
        require(job.state() == State.COMPLETED, "incomplete " + job.state() + " " + job.reason() +
                " pending=" + job.pendingRuns() + " expected=" + job.expected());
        require(delivered.equals(Map.of(job.plan().target(),job.plan().amount())), "final delivery " + delivered);
        require(job.owned().isEmpty() && job.expected().isEmpty() && events.isEmpty(), "unsettled");
        require(committed.equals(job.plan().patternTimes()), "not all recipes executed " + committed);
        ledger();
    }

    long runs(String id) { return committed.getOrDefault(id,0L); }
    long first(String id) { return pushes.stream().filter(p -> p.id.equals(id)).mapToLong(Push::tick).min().orElse(-1L); }

    public long capacity(GraphRecipe<String> r, long proposed) {
        require(proposed > 0, "zero preflight");
        preflights.merge(r.id(),1,Integer::sum);
        if (stallInCapacity && r.id().equals("motor")) job.suspend(true);
        if (tick < busyUntil.getOrDefault(r.id(),0L)) return 0;
        return Math.min(proposed, cap.getOrDefault(r.id(),Long.MAX_VALUE));
    }

    public List<OutputObligations.ReturnChoice<String>> returnChoices(GraphRecipe<String> r, long runs) {
        if (!r.id().equals(variableReturn)) return List.of();
        return List.of(new OutputObligations.ReturnChoice<>(0,"tool",Set.of("tool","damaged"),runs));
    }

    public Outcome push(GraphRecipe<String> r, long count, Map<String, Long> inputs) {
        if (reenter) require(job.tick(this,tick,4096,()->0L)==0,"nested tick");
        require(count <= cap.getOrDefault(r.id(), Long.MAX_VALUE), "exceeded provider capacity");
        require(inputs.equals(r.dispatchInputs(count)), "input amount mismatch");
        if (refusals.getOrDefault(r.id(),0) > 0) {
            rejectedTotal++;
            int left = refusals.merge(r.id(),-1,Integer::sum);
            return (left & 1) == 0 ? Outcome.REJECTED : Outcome.BLOCKED;
        }
        if (captureHandoff && r.id().equals("motor") && during == null) during = job.snapshot();
        if (thrown && r.id().equals("motor")) throw new IllegalStateException("provider");
        if (uncertain && r.id().equals("motor")) return Outcome.IN_DOUBT;
        if (cancelInPush && r.id().equals("motor")) job.cancel();
        inputs.forEach((k,v) -> add(paid,k,v));
        add(committed, r.id(), count);
        pushesThisTick++;
        pushes.add(new Push(r.id(),tick,count));
        long lag = delay.getOrDefault(r.id(),0L);
        r.executionOutputs().forEach((key,n) -> {
            long amount = Math.multiplyExact(n,count);
            if (lag == 0) receive(key,amount);
            else events.add(new Delivery(tick+lag,key,amount));
        });
        return Outcome.ACCEPTED;
    }

    public long deliver(String key, long n) { add(delivered,key,n); return n; }
    public long refund(String key, long n) { add(refunds,key,n); return n; }

    static PlanStep.Batch b(String id, long runs) { return new PlanStep.Batch(id,runs); }
    static GraphRecipe<String> r(String id, String output, long n, Object... kv) {
        var slots = new ArrayList<Slot<String>>();
        for (int i=0; i<kv.length; i+=2) slots.add(new Slot<>((String)kv[i],((Number)kv[i+1]).longValue(),i/2));
        return new GraphRecipe<>(id,id,slots,Map.of(output,n));
    }
    static GraphRecipe<String> gate(String id, String input, String output, String token, long cost) {
        var slots = new ArrayList<Slot<String>>();
        slots.add(new Slot<>(token,1L,0,true,true));
        slots.add(new Slot<>(input,1L,1));
        if (cost > 0) slots.add(new Slot<>("solder",cost,2));
        return new GraphRecipe<>(id,id,slots,Map.of(output,1L,token,1L));
    }
    static GraphPlan<String> plan(List<PlanStep> steps, Collection<GraphRecipe<String>> recipes) {
        return plan(steps,recipes,Map.of());
    }
    static GraphPlan<String> plan(List<PlanStep> steps, Collection<GraphRecipe<String>> recipes, Map<String,Long> extra) {
        var map = new LinkedHashMap<String,GraphRecipe<String>>();
        recipes.forEach(r -> map.put(r.id(),r));
        var root = new PlanStep.Sequence(steps);
        var src = new HashMap<>(PlanVerifier.initial(root,map,"target",1L,Map.of()));
        extra.forEach((k,n) -> add(src,k,n));
        return new GraphPlan<>("target",1,false,root,map,src,Map.of(),Map.of(),GraphPlan.Result.FEASIBLE,0,0);
    }

    static Fixture solder(long owned) {
        long total = 1872L+3*48000;
        var p = plan(List.of(b("gate",1),b("motor",3),b("join",1)),
                List.of(gate("gate","slow","left","die",1872),
                        r("motor","right",1,"solder",48000),
                        r("join","target",1,"left",1,"right",3)),Map.of("solder",Math.max(0,owned-total)));
        var external = new HashMap<>(Map.of("slow",1L));
        if (owned < total) external.put("solder",total-owned);
        return new Fixture(p,external);
    }
}
