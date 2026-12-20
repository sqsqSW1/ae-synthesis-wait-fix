package dev.aewindow;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.ToLongFunction;
import org.cgse.core.GraphRecipe;
import org.cgse.core.PlanStep;

/**
 * Conservative proof for moving a batch before all still-pending earlier nodes.
 * We never credit promised inputs. A write, a tool and a loop-carried key are
 * barriers for that key. Ordinary reads may share only the physical surplus.
 */
public final class Prefix {
    private static final int MAX_KEYS_PER_NODE = 128;
    private final Set<Object> seeds;
    private final Map<Object, Long> reserved = new HashMap<>();
    private final Set<Object> protectedKeys = new HashSet<>();
    private final Set<Object> tokens = new HashSet<>();

    public Prefix(Set<Object> seeds) { this.seeds = seeds; }

    private boolean touched(Object key) {
        return seeds.contains(key) || protectedKeys.contains(key) || reserved.containsKey(key) || tokens.contains(key);
    }

    private static boolean readToken(GraphRecipe<Object> r, Object k, long n) {
        return r.reusableInputs().getOrDefault(k, 0L) == n && !r.executionOutputs().containsKey(k);
    }

    public boolean bounded(GraphRecipe<Object> recipe) {
        return recipe != null && recipe.inputs().size() <= MAX_KEYS_PER_NODE &&
                recipe.outputs().size() <= MAX_KEYS_PER_NODE;
    }

    /** Reservation snapshots can only overestimate demand as earlier leaves shrink. */
    public record Input(Object key, long floor, long unit) {}
    public record Choice(int index, PlanStep.Batch batch, Input[] inputs, long score) {
        public long affordable(ToLongFunction<Object> held) {
            long count = batch.runs();
            for (Input input : inputs) {
                long have = held.applyAsLong(input.key);
                if (have < input.floor) return 0;
                if (input.unit > 0) count = Math.min(count, (have - input.floor) / input.unit);
            }
            return count;
        }
    }

    public Choice check(int index, PlanStep.Batch batch, GraphRecipe<Object> recipe,
                        ToLongFunction<Object> held, boolean preferLong) {
        if (!bounded(recipe) || recipe.batchSensitiveInputs() || batch.runs() <= 0) return null;
        // Any physical read/write of the same key may represent a catalyst or a tool.
        for (Object k : recipe.executionOutputs().keySet()) {
            if (touched(k) || recipe.inputs().containsKey(k)) return null;
        }
        Input[] inputs = new Input[recipe.inputs().size()];
        int i = 0;
        for (var entry : recipe.inputs().entrySet()) {
            Object k = entry.getKey();
            long n = entry.getValue();
            if (seeds.contains(k) || protectedKeys.contains(k)) return null;
            if (readToken(recipe, k, n)) {
                if (reserved.containsKey(k) || held.applyAsLong(k) < n) return null;
                inputs[i++] = new Input(k, n, 0);
            } else {
                if (tokens.contains(k) || recipe.configurationInputs().containsKey(k)) return null;
                long floor = reserved.getOrDefault(k, 0L);
                long have = held.applyAsLong(k);
                if (have < floor || have - floor < n) return null;
                inputs[i++] = new Input(k, floor, n);
            }
        }
        long score = preferLong && recipe.executionOutputs().size() == 1
                ? Durations.score(recipe.executionOutputs().keySet().iterator().next()) : 0;
        return new Choice(index, batch, inputs, score);
    }

    public void include(GraphRecipe<Object> recipe, long runs) {
        for (var entry : recipe.inputs().entrySet()) {
            Object k = entry.getKey();
            long unit = entry.getValue();
            if (readToken(recipe, k, unit)) {
                tokens.add(k);
            } else if (recipe.configurationInputs().containsKey(k)) {
                protectedKeys.add(k);
            } else {
                long old = reserved.getOrDefault(k, 0L);
                long total = runs > (Long.MAX_VALUE - old) / unit ? Long.MAX_VALUE : old + runs * unit;
                reserved.put(k, total);
            }
        }
        protectedKeys.addAll(recipe.executionOutputs().keySet());
    }

    public boolean protect(Set<Object> keys) {
        if (keys.size() > MAX_KEYS_PER_NODE) return false;
        protectedKeys.addAll(keys);
        return true;
    }

    /** Do not expand repeat counts. An incomplete inspection ends the search. */
    public boolean protect(PlanStep root, Map<String, GraphRecipe<Object>> recipes) {
        ArrayDeque<PlanStep> pending = new ArrayDeque<>();
        pending.push(root);
        int work = 0;
        while (!pending.isEmpty()) {
            if (++work > MAX_KEYS_PER_NODE) return false;
            PlanStep node = pending.pop();
            if (node instanceof PlanStep.Batch b) {
                GraphRecipe<Object> recipe = recipes.get(b.recipe());
                if (!bounded(recipe)) return false;
                work += recipe.inputs().size() + recipe.outputs().size();
                if (work > MAX_KEYS_PER_NODE) return false;
                protectedKeys.addAll(recipe.inputs().keySet());
                protectedKeys.addAll(recipe.outputs().keySet());
            } else if (node instanceof PlanStep.Sequence sequence) {
                if (sequence.children().size() > MAX_KEYS_PER_NODE - pending.size() - work) return false;
                pending.addAll(sequence.children());
            } else if (node instanceof PlanStep.Repeat repeat) {
                pending.push(repeat.body());
            } else return false;
        }
        return true;
    }
}
