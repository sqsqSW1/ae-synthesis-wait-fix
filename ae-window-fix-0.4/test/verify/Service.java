package verify;
import java.io.*;
import java.net.*;
import java.util.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.spongepowered.asm.service.*;
import org.spongepowered.asm.launch.platform.container.*;
import org.spongepowered.asm.mixin.transformer.*;
import org.spongepowered.asm.mixin.MixinEnvironment;
public class Service extends MixinServiceAbstract implements IClassProvider,IClassBytecodeProvider {
 public String getName(){return "LocalOffline";}
 public boolean isValid(){return true;}
 public IClassProvider getClassProvider(){return this;}
 public IClassBytecodeProvider getBytecodeProvider(){return this;}
 public ITransformerProvider getTransformerProvider(){return null;}
 public IClassTracker getClassTracker(){return null;}
 public IMixinAuditTrail getAuditTrail(){return null;}
 public Collection<String> getPlatformAgents(){return List.of();}
 public IContainerHandle getPrimaryContainer(){return new ContainerHandleURI(new File("build/testclasses").toURI());}
 public InputStream getResourceAsStream(String n){return getClass().getClassLoader().getResourceAsStream(n);}
 public URL[] getClassPath(){return new URL[0];}
 public Class<?> findClass(String n) throws ClassNotFoundException {return findClass(n,false);}
 public Class<?> findClass(String n,boolean b)throws ClassNotFoundException{return Class.forName(n,b,getClass().getClassLoader());}
 public Class<?> findAgentClass(String n,boolean b)throws ClassNotFoundException{return findClass(n,b);}
 public ClassNode getClassNode(String n)throws ClassNotFoundException,IOException{return getClassNode(n,true);}
 public ClassNode getClassNode(String n,boolean b)throws ClassNotFoundException,IOException {
  try(var in=getResourceAsStream(n.replace('.','/')+".class")){
   if(in==null)throw new ClassNotFoundException(n);
   ClassNode c=new ClassNode(); new ClassReader(in).accept(c,ClassReader.EXPAND_FRAMES);return c;
  }
 }
 public MixinEnvironment.Phase getInitialPhase(){return MixinEnvironment.Phase.DEFAULT;}
 public IMixinTransformer transformer(){return getInternal(IMixinTransformerFactory.class).createTransformer();}
}
