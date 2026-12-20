package local.aediag;

import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLPaths;

@Mod("aedispatchdiag")
public final class Diagnostics {
    public Diagnostics() {
        try {
            Sink.start(FMLPaths.GAMEDIR.get().resolve("logs").resolve("ae-dispatch"));
        } catch (Exception | LinkageError e) {
            System.err.println("[AE Dispatch Diagnostics] Logging unavailable: " + e);
        }
    }
}
