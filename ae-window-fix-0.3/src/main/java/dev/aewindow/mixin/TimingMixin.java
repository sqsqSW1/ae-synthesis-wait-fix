package dev.aewindow.mixin;

import dev.aewindow.Durations;
import dev.aewindow.Settings;
import java.util.HashMap;
import java.util.Map;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "org.cgse.core.JitPoolTiming", remap = false)
abstract class TimingMixin {
    @Shadow private boolean enabled;
    @Shadow private long now;
    @Unique private Map<Object, Long> aewindow$began;

    @Inject(method = "confirmed", at = @At("RETURN"))
    private void aewindow$start(Map<Object, Long> outputs, Map<Object, Long> outstanding, CallbackInfo ci) {
        Settings s = Settings.current;
        if (!enabled || !s.enabled() || !s.preferLong() || outputs.size() != 1) return;
        Object key = outputs.keySet().iterator().next();
        if (!outstanding.containsKey(key)) return;
        if (aewindow$began == null) aewindow$began = new HashMap<>();
        if (aewindow$began.size() < 512) aewindow$began.putIfAbsent(key, now);
    }

    @Inject(method = "drained", at = @At("HEAD"))
    private void aewindow$finish(Object key, CallbackInfo ci) {
        if (aewindow$began == null) return;
        Long start = aewindow$began.remove(key);
        if (enabled && start != null) Durations.observe(key, now - start);
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void aewindow$reset(long tick, boolean enable, CallbackInfo ci) {
        if (!enable) aewindow$began = null;
    }
}
