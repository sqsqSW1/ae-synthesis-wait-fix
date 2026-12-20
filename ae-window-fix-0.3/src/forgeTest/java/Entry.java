package probe;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.client.main.Main", remap = false, priority = 1800)
abstract class Entry {
    @Inject(method = "main([Ljava/lang/String;)V", at = @At("HEAD"), cancellable = true)
    private static void aewindowprobe$check(String[] args, CallbackInfo ci) throws Exception {
        ci.cancel();
        validation.ForgeProbe.run();
    }
}
