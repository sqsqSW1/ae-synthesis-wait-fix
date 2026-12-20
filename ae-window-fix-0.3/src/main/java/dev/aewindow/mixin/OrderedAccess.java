package dev.aewindow.mixin;

import org.cgse.core.PlanStep;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "org.cgse.core.JitOrderedRegion", remap = false)
public interface OrderedAccess {
    @Accessor("original") PlanStep aewindow$original();
}
