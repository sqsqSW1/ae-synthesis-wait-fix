package harness;

import java.io.IOException;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.mixin.transformer.IMixinTransformer;
import org.spongepowered.asm.service.MixinService;

/** Offline host for the real Sponge transformer. Never shipped in the mod. */
public final class Boot extends ClassLoader {
    static final Boot INSTANCE = new Boot();
    private IMixinTransformer transformer;

    public static void main(String[] args) throws Exception {
        Thread.currentThread().setContextClassLoader(INSTANCE);
        if (!args[0].equals("baseline")) {
            MixinBootstrap.init();
            Mixins.addConfiguration("aewindow.mixins.json");
            var phase = MixinEnvironment.class.getDeclaredMethod("gotoPhase", MixinEnvironment.Phase.class);
            phase.setAccessible(true);
            phase.invoke(null, MixinEnvironment.Phase.DEFAULT);
            MixinEnvironment.getCurrentEnvironment().setSide(MixinEnvironment.Side.SERVER);
            INSTANCE.transformer = ((TestService) MixinService.getService()).transformer();
        }
        Class<?> suite = Class.forName("org.cgse.core.WindowRegression", true, INSTANCE);
        suite.getMethod("run", String.class).invoke(null, args[0]);
        for (int i=1; i<args.length; i++) {
            Class<?> test = Class.forName("org.cgse.core." + args[i], true, INSTANCE);
            try {
                var main = test.getDeclaredMethod("main",String[].class);
                main.setAccessible(true);
                main.invoke(null, (Object)new String[0]);
            } catch (NoSuchMethodException notStandalone) {
                var run = test.getDeclaredMethod("run");
                run.setAccessible(true);
                run.invoke(null);
            }
            System.out.println("PASS upstream " + args[i] + " " + args[0]);
        }
    }

    @Override protected synchronized Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        if (!name.startsWith("org.cgse.") && !name.startsWith("dev.aewindow."))
            return super.loadClass(name,resolve);
        Class<?> cls = findLoadedClass(name);
        if (cls == null) {
            try (var in = getResourceAsStream(name.replace('.','/') + ".class")) {
                if (in == null) throw new ClassNotFoundException(name);
                byte[] data = in.readAllBytes();
                if (transformer != null) data = transformer.transformClassBytes(name,name,data);
                cls = defineClass(name,data,0,data.length);
            } catch (IOException e) { throw new ClassNotFoundException(name,e); }
        }
        if (resolve) resolveClass(cls);
        return cls;
    }
}
