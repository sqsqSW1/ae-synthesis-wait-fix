package local.aediag.mixin;

import java.util.Map;
import local.aediag.Trace;
import org.cgse.core.GraphJobRuntime;
import org.cgse.core.GraphRecipe;
import org.gtlcore.gtlcore.integration.ae2.graph.GtlExecutionAdapter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value=GtlExecutionAdapter.class, remap=false)
abstract class ProviderProbe {
    @Shadow public abstract String reason();

    @Inject(method="capacity(Lorg/cgse/core/GraphRecipe;J)J",at=@At("RETURN"))
    private void aedd$capacity(GraphRecipe<?> recipe, long requested, CallbackInfoReturnable<Long> info) {
        Trace.offer(recipe, requested, info.getReturnValueJ(), reason());
    }
    @Inject(method="push(Lorg/cgse/core/GraphRecipe;JLjava/util/Map;)Lorg/cgse/core/GraphJobRuntime$Outcome;",
            at=@At("RETURN"))
    private void aedd$push(GraphRecipe<?> recipe, long runs, Map<?,?> inputs,
                          CallbackInfoReturnable<GraphJobRuntime.Outcome> info) {
        Trace.push(recipe, runs, info.getReturnValue(), reason());
    }
}
