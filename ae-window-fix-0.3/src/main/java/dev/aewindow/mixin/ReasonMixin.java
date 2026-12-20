package dev.aewindow.mixin;

import dev.aewindow.ItemEvidence;
import dev.aewindow.Settings;
import org.cgse.core.GraphJobRuntime;
import org.gtlcore.gtlcore.integration.ae2.crafting.CraftingDispatchReason;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "org.gtlcore.gtlcore.integration.ae2.graph.GraphCpuController", remap = false)
abstract class ReasonMixin {
    @Shadow private GraphJobRuntime<Object> runtime;

    @Inject(method = "reasonMask(Lappeng/api/stacks/AEKey;)I", at = @At("RETURN"), cancellable = true)
    private void aewindow$reason(@Coerce Object key, CallbackInfoReturnable<Integer> ci) {
        Settings s = Settings.current;
        if (!s.enabled() || !s.itemHints() || runtime == null ||
                runtime.backend() != GraphJobRuntime.Backend.JIT_GRAPH ||
                ci.getReturnValueI() != CraftingDispatchReason.WAITING_FOR_INPUTS.mask() ||
                !"WAIT_INPUT".equals(runtime.reason())) return;
        // Zero is GTL's existing "not checked" state. Preserve specific item,
        // power, provider, suspension and in-flight flags without new packets.
        if (!((ItemEvidence) (Object) runtime).aewindow$missing(key)) ci.setReturnValue(0);
    }
}
