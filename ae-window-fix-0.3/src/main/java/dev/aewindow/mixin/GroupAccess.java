package dev.aewindow.mixin;

import java.util.Set;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "org.cgse.core.JitGraphScheduler$Group", remap = false)
public interface GroupAccess {
    @Accessor("keys") Set<Object> aewindow$keys();
}
