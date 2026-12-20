package dev.aewindow;

import java.io.InputStream;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Check original class resources before selecting any of the cooperating mixins. */
public final class Compatibility implements IMixinConfigPlugin {
    private static final Map<String,String> EXPECTED = Map.of(
        "org/cgse/core/JitGraphScheduler", "04d4da52dc8828eb6dad31ef480eddf9edcce911ddc9c2b42a80bdacd4436c35",
        "org/cgse/core/JitGraphScheduler$Window", "c77f322af39ff03fa0db5aaac481bd95d7c4e4a1a60de778ac805083e8b61f8c",
        "org/cgse/core/JitGraphScheduler$Group", "8f7cfacdc23174cf13441f0d8170cd24c85750b799f8a238c662ad8b045f4173",
        "org/cgse/core/JitOrderedRegion", "c3a05f73602bf9cbd29393faeba70373487fe6650113027707d8fe8ef813906b",
        "org/cgse/core/JitPoolTiming", "465e356d12a1fc4f737d6daebd613ff3b070f8b0b6c053feb2826ede4946f005",
        "org/cgse/core/GraphRecipe", "9216bdac3f802e0c6c7624898063b277ce8e473dfe6366b51490ced4bea51ed4",
        "org/cgse/core/GraphJobRuntime", "a15dfaf7e227842a58fc8ca9a863558425fb0339f6fdd9b5f067da08a89b3ccf",
        "org/gtlcore/gtlcore/integration/ae2/graph/GraphCpuController", "914971953488af2994881da12d07caeeaf1082422bc400d6e9796f5a0d60f6a8",
        "org/gtlcore/gtlcore/integration/ae2/crafting/CraftingDispatchReason", "a386d064f24e5db37030665b0c1c356021f5f164524502c7b5cb432f98e0758d");
    private boolean matched;

    @Override public void onLoad(String pkg) {
        if ("false".equalsIgnoreCase(System.getProperty("aewindow.enabled"))) {
            System.out.println("[AEWindow] disabled by JVM option");
            return;
        }
        try {
            MessageDigest hash = MessageDigest.getInstance("SHA-256");
            for (var entry : EXPECTED.entrySet()) {
                String file = entry.getKey() + ".class";
                try (InputStream in = getClass().getClassLoader().getResourceAsStream(file)) {
                    if (in == null || !entry.getValue().equals(HexFormat.of().formatHex(hash.digest(in.readAllBytes())))) {
                        System.err.println("[AEWindow] missing or unsupported " + file + " - skipping all mixins");
                        return;
                    }
                }
            }
            matched = true;
            System.out.println("[AEWindow] matched GTLCore 1.2.3.4 and CGSE 0.5.0");
        } catch (Exception e) {
            System.err.println("[AEWindow] compatibility check failed, skipping all mixins: " + e);
        }
    }
    @Override public boolean shouldApplyMixin(String target, String mixin) { return matched; }
    @Override public String getRefMapperConfig() { return null; }
    @Override public List<String> getMixins() { return null; }
    @Override public void acceptTargets(Set<String> targets, Set<String> other) {}
    @Override public void preApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
    @Override public void postApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
}
