package dev.aewindow;

import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLPaths;

@Mod("aewindowfix")
@Mod.EventBusSubscriber(modid = "aewindowfix")
public final class AEWindowFix {
    public AEWindowFix() {
        Settings.install(FMLPaths.CONFIGDIR.get());
    }

    @SubscribeEvent public static void onTick(TickEvent.ServerTickEvent event) {
        // A config-disabled A/B control still needs the same tick telemetry.
        if (!Settings.current.enabled() && !Settings.current.trace()) return;
        if (event.phase == TickEvent.Phase.START) TickBudget.start(System.nanoTime());
        else TickBudget.end(System.nanoTime());
    }

    @SubscribeEvent public static void onStop(ServerStoppedEvent event) {
        TickBudget.reset();
        Durations.reset();
    }
}
