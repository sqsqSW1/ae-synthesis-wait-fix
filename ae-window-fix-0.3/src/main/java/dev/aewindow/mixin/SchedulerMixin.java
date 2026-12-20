package dev.aewindow.mixin;

import dev.aewindow.Lookahead;
import dev.aewindow.Prefix;
import dev.aewindow.Settings;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.function.ToLongFunction;
import org.cgse.core.GraphPlan;
import org.cgse.core.GraphRecipe;
import org.cgse.core.PlanStep;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "org.cgse.core.JitGraphScheduler", remap = false)
abstract class SchedulerMixin {
    @Shadow @Final private List<PlanStep.Batch> leaves;
    @Shadow @Final private Map<String, GraphRecipe<Object>> recipes;
    @Shadow @Final private Map<Integer, ?> ordered;
    @Shadow @Final private Map<Integer, ?> groups;
    @Shadow @Final private ArrayDeque<?> windows;
    @Shadow private ArrayDeque<Integer> ready;
    @Shadow private int head;
    @Shadow private int active;
    @Shadow private PlanStep.Batch offered;
    @Shadow private void clear(boolean accepted) { throw new AssertionError(); }

    @Unique private Lookahead aewindow$scan;
    @Unique private boolean aewindow$hasHoles;

    @Inject(method = "<init>(Lorg/cgse/core/GraphPlan;Lorg/cgse/core/PlanStep;Z)V", at = @At("RETURN"))
    private void aewindow$init(GraphPlan<Object> plan, PlanStep pending, boolean serialOnly, CallbackInfo ci) {
        if (!serialOnly && !windows.isEmpty() && Settings.current.enabled()) {
            aewindow$scan = new Lookahead(leaves, recipes, ordered, groups, plan.seeds().keySet());
        }
    }

    // Window queues keep their original indices. Drop completed entries only at the
    // ends, the two positions native poll can select. No full-queue copy per grant.
    @Inject(method = "poll(JLjava/util/function/ToLongFunction;Ljava/util/function/ToLongFunction;)Lorg/cgse/core/PlanStep$Batch;",
            at = @At("HEAD"))
    private void aewindow$prune(long tick, ToLongFunction<Object> held, ToLongFunction<Object> forecast,
                               CallbackInfoReturnable<PlanStep.Batch> ci) {
        if (!aewindow$hasHoles) return;
        while (!ready.isEmpty() && leaves.get(ready.getFirst()).runs() == 0) ready.removeFirst();
        while (!ready.isEmpty() && leaves.get(ready.getLast()).runs() == 0) ready.removeLast();
    }

    @Inject(method = "poll(JLjava/util/function/ToLongFunction;Ljava/util/function/ToLongFunction;)Lorg/cgse/core/PlanStep$Batch;",
            at = @At("RETURN"), cancellable = true)
    private void aewindow$borrow(long tick, ToLongFunction<Object> held, ToLongFunction<Object> forecast,
                                CallbackInfoReturnable<PlanStep.Batch> ci) {
        if (ci.getReturnValue() != null || aewindow$scan == null || active >= 0 || offered != null
                || windows.isEmpty() || !ready.isEmpty() || forecast == null) return;
        int closed = ((WindowAccess) windows.getFirst()).aewindow$start();
        Prefix.Choice grant = aewindow$scan.select(tick, head, closed, held);
        if (grant == null) return;
        active = grant.index();
        // CGSE subtracts accepted runs from offered.runs(). It must see the full leaf!
        offered = grant.batch();
        ci.setReturnValue(offered);
    }

    @Inject(method = "limit", at = @At("RETURN"), cancellable = true)
    private void aewindow$limit(long requested, ToLongFunction<Object> forecast, CallbackInfoReturnable<Long> ci) {
        if (aewindow$scan != null && aewindow$scan.selected >= 0) {
            ci.setReturnValue(Math.min(ci.getReturnValueJ(), aewindow$scan.allowance));
        }
    }

    @Inject(method = "accepted", at = @At("RETURN"))
    private void aewindow$commit(long runs, CallbackInfo ci) {
        Lookahead scan = aewindow$scan;
        if (scan == null) return;
        if (scan.selected >= 0) {
            // CGSE appended an unfinished batch to ready. It still has its single
            // canonical slot in the unopened window, so remove the extra reference.
            if (leaves.get(scan.selected).runs() > 0) {
                if (!ready.isEmpty() && ready.getLast() == scan.selected) ready.removeLast();
                else ready.removeLastOccurrence(scan.selected);
            } else aewindow$hasHoles = true;
            scan.success(runs);
        } else scan.wake();

        // Native code tests start == head. Completing a future window's first
        // leaf early can jump past that equality, even across several windows.
        if (aewindow$hasHoles) {
            while (!windows.isEmpty() && ((WindowAccess) windows.getFirst()).aewindow$start() <= head) {
                ready = ((WindowAccess) windows.removeFirst()).aewindow$queue();
            }
        }
    }

    // A borrowed node never joins the active window's retry or material queues.
    // The runtime has already decided whether to restore escrow before retry().
    @Inject(method = "retry(JJ)V", at = @At("HEAD"), cancellable = true)
    private void aewindow$retry(long due, long ticket, CallbackInfo ci) {
        if (aewindow$scan == null || aewindow$scan.selected < 0) return;
        aewindow$scan.retry(due);
        clear(false);
        ci.cancel();
    }

    @Inject(method = "waitFor", at = @At("HEAD"), cancellable = true)
    private void aewindow$wait(Object missing, boolean capacity, CallbackInfo ci) {
        if (aewindow$scan == null || aewindow$scan.selected < 0) return;
        aewindow$scan.retry(Long.MIN_VALUE);
        clear(false);
        ci.cancel();
    }

    @Inject(method = "resourceChanged", at = @At("RETURN"))
    private void aewindow$wake(Object key, CallbackInfo ci) {
        if (aewindow$scan != null) aewindow$scan.wake();
    }
}
