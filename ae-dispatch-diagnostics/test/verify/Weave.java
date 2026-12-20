package verify;
import java.nio.file.*;
import java.util.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.service.MixinService;

public class Weave {
 public static void main(String[] args)throws Exception{
  MixinBootstrap.init();
  Mixins.addConfiguration("aedispatchdiag.mixins.json");
  Service svc=(Service)MixinService.getService();
  var transformer=svc.transformer();
  check(transformer,svc,"org.cgse.core.GraphJobRuntime","enter","leave");
  check(transformer,svc,"org.cgse.core.JitGraphScheduler","pick","blocked","limit");
  check(transformer,svc,"org.gtlcore.gtlcore.integration.ae2.graph.GtlExecutionAdapter","offer","push");
 }
 static void check(org.spongepowered.asm.mixin.transformer.IMixinTransformer t, Service svc,String n,String... calls)throws Exception{
  String path=n.replace('.','/')+".class";
  byte[] b;
  try(var stream=svc.getResourceAsStream(path)){b=t.transformClassBytes(n,n,stream.readAllBytes());}
  ClassNode c=new ClassNode(); new ClassReader(b).accept(c,ClassReader.EXPAND_FRAMES);
  Set<String> seen=new TreeSet<>(); Set<String> injected=new TreeSet<>();
  for(MethodNode m:c.methods) {
   new Analyzer<>(new BasicVerifier()).analyze(c.name,m);
   for(AbstractInsnNode ins:m.instructions) if(ins instanceof MethodInsnNode i) {
    if(i.owner.equals("local/aediag/Trace"))seen.add(i.name);
    if(i.owner.equals(c.name) && i.name.contains("aedd$"))injected.add(m.name);
    if(i.name.equals("setReturnValue") || i.name.equals("cancel") && m.name.contains("aedd$"))throw new AssertionError(i.name);
   }
  }
  System.out.println(n+" callbacks="+seen+" targets="+injected);
  if(!seen.containsAll(List.of(calls)) || injected.size()<calls.length-1 || injected.isEmpty())throw new AssertionError(n);
  Path target=Path.of("build/transformed").resolve(path);
  Files.createDirectories(target.getParent());Files.write(target,b);
 }
}
