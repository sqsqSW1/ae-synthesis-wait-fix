package harness;

import java.io.*;
import java.net.URL;
import java.util.*;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.service.*;
import org.spongepowered.asm.launch.platform.container.*;
import org.spongepowered.asm.logging.*;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.transformer.*;

@SuppressWarnings("deprecation") // Mixin 0.8.5 still declares IClassProvider.getClassPath().
public final class TestService extends MixinServiceAbstract implements IClassProvider, IClassBytecodeProvider {
    public String getName() { return "AE Window offline tests"; }
    public boolean isValid() { return true; }
    public MixinEnvironment.Phase getInitialPhase() { return MixinEnvironment.Phase.PREINIT; }
    public MixinEnvironment.CompatibilityLevel getMaxCompatibilityLevel() { return MixinEnvironment.CompatibilityLevel.JAVA_17; }
    public IClassProvider getClassProvider() { return this; }
    public IClassBytecodeProvider getBytecodeProvider() { return this; }
    public IClassTracker getClassTracker() { return null; }
    public ITransformerProvider getTransformerProvider() { return null; }
    public IMixinAuditTrail getAuditTrail() { return null; }
    public Collection<String> getPlatformAgents() { return List.of(); }
    public IContainerHandle getPrimaryContainer() { return new ContainerHandleVirtual("test"); }
    public InputStream getResourceAsStream(String name) { return Boot.INSTANCE.getResourceAsStream(name); }
    public URL[] getClassPath() { return new URL[0]; }
    public Class<?> findClass(String name) throws ClassNotFoundException { return findClass(name,false); }
    public Class<?> findClass(String name, boolean init) throws ClassNotFoundException {
        return Class.forName(name,init,Boot.INSTANCE);
    }
    public Class<?> findAgentClass(String name, boolean init) throws ClassNotFoundException {
        return Class.forName(name,init,getClass().getClassLoader());
    }
    public ClassNode getClassNode(String name, boolean transform) throws ClassNotFoundException, IOException {
        return getClassNode(name);
    }
    public ClassNode getClassNode(String name) throws ClassNotFoundException, IOException {
        try (var stream = getResourceAsStream(name.replace('.','/') + ".class")) {
            if (stream == null) throw new ClassNotFoundException(name);
            ClassNode node = new ClassNode();
            new ClassReader(stream).accept(node, ClassReader.EXPAND_FRAMES);
            return node;
        }
    }
    protected ILogger createLogger(String name) { return new LoggerAdapterConsole(name); }
    IMixinTransformer transformer() { return getInternal(IMixinTransformerFactory.class).createTransformer(); }
}
