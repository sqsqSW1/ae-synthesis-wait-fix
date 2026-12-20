package local.aediag.mixin;

import local.aediag.Trace;
import org.cgse.core.GraphJobRuntime;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value=GraphJobRuntime.class, remap=false)
abstract class RuntimeProbe {
    @Inject(method="tick(Lorg/cgse/core/GraphJobRuntime$Adapter;JI)I", at=@At("HEAD"))
    private void aedd$enter(GraphJobRuntime.Adapter<?> adapter, long tick, int budget,
                            CallbackInfoReturnable<Integer> info) {
        Trace.enter((GraphJobRuntime<?>)(Object)this, tick, budget);
    }

    @Inject(method="tick(Lorg/cgse/core/GraphJobRuntime$Adapter;JI)I", at=@At("RETURN"))
    private void aedd$leave(GraphJobRuntime.Adapter<?> adapter, long tick, int budget,
                            CallbackInfoReturnable<Integer> info) {
        Trace.leave((GraphJobRuntime<?>)(Object)this, info.getReturnValueI());
    }
}
