package dev.aewindow;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.ToLongFunction;
import org.cgse.core.GraphPlan;
import org.cgse.core.GraphRecipe;

/** An incomplete, absent, ambiguous or oversized lookup reports no proven shortage. */
public final class ItemIndex {
    public final GraphPlan<Object> plan;
    private final Iterator<GraphRecipe<Object>> remaining;
    private final Map<Object, List<GraphRecipe<Object>>> producers = new HashMap<>();
    private int entries;
    private boolean unsupported;

    public ItemIndex(GraphPlan<Object> plan) {
        this.plan = plan;
        remaining = plan.recipes().values().iterator();
        unsupported = plan.recipes().size() > 8192;
    }

    public boolean missing(Object output, Map<String, BigInteger> pending, ToLongFunction<Object> held) {
        if (unsupported) return false;
        for (int step = 0; step < 24 && remaining.hasNext(); step++) {
            var r = remaining.next();
            entries += r.executionOutputs().size();
            if (entries > 32768 || r.executionOutputs().size() > 128) {
                unsupported = true;
                producers.clear();
                return false;
            }
            for (Object key : r.executionOutputs().keySet()) {
                producers.computeIfAbsent(key, ignored -> new ArrayList<>()).add(r);
            }
        }
        if (remaining.hasNext()) return false;
        var possibilities = producers.get(output);
        if (possibilities == null || possibilities.size() > 32) return false;
        boolean found = false;
        for (var r : possibilities) {
            if (!pending.containsKey(r.id())) continue;
            if (r.inputs().size() > 128) return false;
            found = true;
            boolean shortInput = false;
            for (var input : r.inputs().entrySet()) {
                if (held.applyAsLong(input.getKey()) < input.getValue()) { shortInput = true; break; }
            }
            if (!shortInput) return false;
        }
        return found;
    }
}
