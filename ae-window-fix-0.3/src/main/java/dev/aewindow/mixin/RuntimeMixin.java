package dev.aewindow.mixin;

import dev.aewindow.ItemEvidence;
import dev.aewindow.ItemIndex;
import dev.aewindow.JobTrace;
import dev.aewindow.Settings;
import java.math.BigInteger;
import java.util.Map;
import java.util.function.LongSupplier;
import org.cgse.core.GraphJobRuntime;
import org.cgse.core.GraphPlan;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = GraphJobRuntime.class, remap = false)
abstract class RuntimeMixin implements ItemEvidence {
    @Shadow @Final private Map<String, BigInteger> pendingRuns;
    @Shadow public abstract GraphPlan<Object> plan();
    @Shadow public abstract long held(Object key);
    @Unique private ItemIndex aewindow$index;
    @Shadow @Final private GraphJobRuntime.Backend backend;
    @Shadow private GraphJobRuntime.State state;
    @Shadow private long dispatches;
    @Shadow private long rejections;
    @Shadow private long checks;
    @Shadow private boolean suspended;
    @Shadow private String reason;
    @Unique private boolean aewindow$restored;
    @Unique private JobTrace aewindow$trace;

    @Inject(method = "<init>(Lorg/cgse/core/GraphJobRuntime$Snapshot;)V", at = @At("RETURN"))
    private void aewindow$restored(GraphJobRuntime.Snapshot<Object> saved, CallbackInfo ci) {
        aewindow$restored = true;
    }

    @Inject(method = "dispatch", at = @At("HEAD"))
    private void aewindow$begin(GraphJobRuntime.Adapter<Object> adapter, long tick, int quota,
                               LongSupplier clock, CallbackInfoReturnable<Integer> ci) {
        if (!Settings.current.trace() || backend != GraphJobRuntime.Backend.JIT_GRAPH) return;
        if (aewindow$trace == null) aewindow$trace = new JobTrace(aewindow$restored);
        aewindow$trace.begin(tick, quota, state == GraphJobRuntime.State.RUNNING, suspended);
    }

    @Inject(method = "dispatch", at = @At("RETURN"))
    private void aewindow$end(GraphJobRuntime.Adapter<Object> adapter, long tick, int quota,
                             LongSupplier clock, CallbackInfoReturnable<Integer> ci) {
        if (aewindow$trace != null && Settings.current.trace())
            aewindow$trace.record(tick, ci.getReturnValueI(), state, dispatches, rejections, checks,
                    pendingRuns.size(), reason);
    }

    @Override public boolean aewindow$missing(Object output) {
        if (aewindow$index == null || aewindow$index.plan != plan()) aewindow$index = new ItemIndex(plan());
        return aewindow$index.missing(output, pendingRuns, this::held);
    }
}
