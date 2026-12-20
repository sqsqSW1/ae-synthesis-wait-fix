package local.aediag.mixin;

import java.util.function.ToLongFunction;
import local.aediag.Trace;
import org.cgse.core.PlanStep;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(targets="org.cgse.core.JitGraphScheduler", remap=false)
abstract class SchedulerProbe {
    @Inject(method="poll(JLjava/util/function/ToLongFunction;Ljava/util/function/ToLongFunction;)Lorg/cgse/core/PlanStep$Batch;",
            at=@At("RETURN"))
    private void aedd$poll(long tick, ToLongFunction<?> available, ToLongFunction<?> forecast,
                           CallbackInfoReturnable<PlanStep.Batch> info) {
        Trace.pick(this, info.getReturnValue());
    }
    @Inject(method="blocked(Ljava/lang/Object;)V",at=@At("HEAD"))
    private void aedd$blocked(Object key, CallbackInfo info) {
        Trace.blocked(key, false);
    }
    @Inject(method="capacityBlocked(Ljava/lang/Object;)V",at=@At("HEAD"))
    private void aedd$capacity(Object key, CallbackInfo info) {
        Trace.blocked(key, true);
    }
    @Inject(method="limit(JLjava/util/function/ToLongFunction;)J",at=@At("RETURN"))
    private void aedd$limit(long requested, ToLongFunction<?> forecast, CallbackInfoReturnable<Long> info) {
        Trace.limit(requested, info.getReturnValueJ());
    }
}
