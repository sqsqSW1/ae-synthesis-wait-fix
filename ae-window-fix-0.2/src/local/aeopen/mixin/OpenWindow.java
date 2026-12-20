package local.aeopen.mixin;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.function.ToLongFunction;
import org.cgse.core.PlanStep;
import local.aeopen.Gate;

@Mixin(targets="org.cgse.core.JitGraphScheduler",remap=false)
abstract class OpenWindow {
    @Unique private long aew$next;
    @Inject(method="poll(JLjava/util/function/ToLongFunction;Ljava/util/function/ToLongFunction;)Lorg/cgse/core/PlanStep$Batch;",at=@At("HEAD"))
    private void aew$poll(long tick, ToLongFunction<?> available, ToLongFunction<?> forecast,
                          CallbackInfoReturnable<PlanStep.Batch> info) {
        if(tick >= aew$next && available!=null && Gate.tryOpen(this,available,tick)) aew$next=tick+10;
    }
}