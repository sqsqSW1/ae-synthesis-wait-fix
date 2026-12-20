package dev.aewindow.mixin;

import java.util.ArrayDeque;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "org.cgse.core.JitGraphScheduler$Window", remap = false)
public interface WindowAccess {
    @Accessor("start") int aewindow$start();
    @Accessor("queue") ArrayDeque<Integer> aewindow$queue();
}
