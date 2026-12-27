package verify;
import java.util.*;
import org.cgse.core.*;
public class Scenario implements GraphJobRuntime.Adapter<String>{
 int tick,delivered;
 Map<String,Integer> first=new LinkedHashMap<>();
 Map<String,Long> dispatched=new HashMap<>(),returns=new LinkedHashMap<>();
 boolean retry, partial, delayed; int due=-1;
 public long capacity(GraphRecipe<String> r,long n){
    return partial&&r.id().equals("parallel")?1:n;
 }
 public GraphJobRuntime.Outcome push(GraphRecipe<String> r,long n,Map<String,Long> in){
    if(retry&&r.id().equals("parallel")){retry=false;return GraphJobRuntime.Outcome.REJECTED;}
    first.putIfAbsent(r.id(),tick);
    dispatched.merge(r.id(),n,Long::sum);
    if(delayed && r.id().equals("parallel"))due=tick+300;
    else if(!r.id().equals("slow"))r.executionOutputs().forEach((k,v)->returns.merge(k,v*n,Long::sum));
    return GraphJobRuntime.Outcome.ACCEPTED;
 }
 public long deliver(String key,long n){delivered+=n;return n;}
 public long refund(String key,long n){return n;}
 static GraphRecipe<String> recipe(String name,Map<String,Long> in,String output,boolean cfg){
    List<GraphRecipe.Slot<String>> slots=new ArrayList<>();
    in.forEach((k,v)->slots.add(new GraphRecipe.Slot<>(k,v,slots.size())));
    if(cfg)slots.add(new GraphRecipe.Slot<>("tool",1,slots.size(),true,true));
    return new GraphRecipe<>(name,name,slots,cfg?Map.of(output,1L,"tool",1L):Map.of(output,1L));
 }
 void run(boolean patched,String mode){
    boolean shortfall=mode.equals("shortfall"), shared=mode.equals("shared")||shortfall,reverse=mode.equals("reverse");
    delayed=mode.equals("twoSlow"); retry=mode.equals("retry"); partial=mode.equals("partial");
    var stock=Map.of("ore",1L,"tool",1L,"rod",shared?43L:42L);
    Map<String,GraphRecipe<String>> recipes=new LinkedHashMap<>();
    var steps=new ArrayList<PlanStep>();
    for(var r:List.of(recipe("slow",Map.of("ore",1L),"intermediate",false),
        recipe("waiting",shared?Map.of("intermediate",1L,"rod",1L):Map.of("intermediate",1L),"plate",!reverse),
        recipe("parallel",Map.of("rod",1L),"powder",reverse),
        recipe("final",Map.of("plate",1L,"powder",42L),"result",false))){
        recipes.put(r.id(),r);
        steps.add(new PlanStep.Batch(r.id(),r.id().equals("parallel")?42:1));
    }
    var plan=new GraphPlan<>("result",1L,false,new PlanStep.Sequence(steps),recipes,stock,Map.of(),Map.of(),GraphPlan.Result.FEASIBLE,1L,0L);
    var initial=new HashMap<>(stock); if(shortfall)initial.put("rod",42L);
    var rt=new GraphJobRuntime<>(plan,initial,shortfall?Map.of("rod",1L):Map.<String,Long>of(),Map.of(),GraphJobRuntime.Backend.JIT_GRAPH);
    for(tick=0;tick<1200&&!rt.finished();tick+=4){
        if(tick==400 && shortfall && rt.accept("rod",1,false)!=1)throw new AssertionError();
        if(tick==400 && rt.accept("intermediate",1,false)!=1)throw new AssertionError();
        if(tick==due && rt.accept("powder",42,false)!=42)throw new AssertionError();
        rt.tick(this,tick,4096);
        returns.forEach((k,v)->{if(rt.accept(k,v,false)!=v)throw new AssertionError(k);});
        returns.clear();
    }
    System.out.println(mode+" "+first+" delivered="+delivered+" "+rt.state()+" "+dispatched);
    if(delayed && (first.get("final")<due || (first.get("final")<500)!=patched))throw new AssertionError();
    if(!rt.finished()||delivered!=1||!dispatched.equals(Map.of("slow",1L,"waiting",1L,"parallel",42L,"final",1L))
        ||first.get("waiting")<400||first.get("final")<400||rt.held("rod")!=0||
        (first.get("parallel")<400)!=(patched&&!shortfall))throw new AssertionError(mode);
 }
 static void checkReserve() throws Exception {
    Class<?> c=Class.forName("local.aeopen.Gate$Claims");
    var ctor=c.getDeclaredConstructor();ctor.setAccessible(true);
    Object reserve=ctor.newInstance();
    var add=c.getDeclaredMethod("add",GraphRecipe.class,long.class);add.setAccessible(true);
    var allow=c.getDeclaredMethod("permits",GraphRecipe.class,long.class,java.util.function.ToLongFunction.class);allow.setAccessible(true);
    add.invoke(reserve,recipe("export",Map.of("solder",144L),"buffer",false),3L);
    add.invoke(reserve,recipe("extended",Map.of("solder",1440L),"extended",false),1L);
    var motor=recipe("motor",Map.of("solder",48000L),"motor",false);
    for(long amount:new long[]{2300880,145872,145871}){
        java.util.function.ToLongFunction<Object> owned=k->amount;
        boolean pass=(boolean)allow.invoke(reserve,motor,3L,owned);
        if(pass!=(amount>=145872))throw new AssertionError();
        System.out.println("J2 solder="+amount+" permit="+pass);
    }
 }
 static void boundaries() throws Exception {
    Class<?> c=Class.forName("local.aeopen.Gate$Claims");
    var ctor=c.getDeclaredConstructor();ctor.setAccessible(true);
    Object state=ctor.newInstance();
    var add=c.getDeclaredMethod("add",GraphRecipe.class,long.class);add.setAccessible(true);
    var allow=c.getDeclaredMethod("permits",GraphRecipe.class,long.class,java.util.function.ToLongFunction.class);allow.setAccessible(true);
    var clear=c.getDeclaredMethod("clear");clear.setAccessible(true);
    java.util.function.ToLongFunction<Object> max=k->Long.MAX_VALUE;
    var use=recipe("use",Map.of("rod",2L),"part",false);
    add.invoke(state,recipe("huge",Map.of("rod",3L),"bulk",false),Long.MAX_VALUE);
    if((boolean)allow.invoke(state,use,1L,max))throw new AssertionError("overflow");
    clear.invoke(state);
    if(!(boolean)allow.invoke(state,use,1L,max))throw new AssertionError("stale reserve");
    var reusable=recipe("reuse",Map.of("rod",1L),"result",true);
    var physical=new GraphRecipe<>("physical","physical",List.of(
        new GraphRecipe.Slot<>("tool",1,0,true,false),
        new GraphRecipe.Slot<>("x",1,1)),Map.of("output",1L,"tool",1L));
    add.invoke(state,physical,1L);
    if((boolean)allow.invoke(state,reusable,1L,max))throw new AssertionError("physical tool");
    clear.invoke(state);
    add.invoke(state,reusable,1L);
    if((boolean)allow.invoke(state,physical,1L,max))throw new AssertionError("tool conflict");
    clear.invoke(state);
    java.util.function.ToLongFunction<Object> absent=k->k.equals("tool")?0:100;
    if((boolean)allow.invoke(state,reusable,1L,absent))throw new AssertionError("missing tool");
    var mixed=new GraphRecipe<>("mixed","mixed",List.of(new GraphRecipe.Slot<>("tool",1,0,true,true),
        new GraphRecipe.Slot<>("tool",1,1)),Map.of("mixedout",1L,"tool",1L));
    add.invoke(state,mixed,1L);
    if((boolean)allow.invoke(state,reusable,1L,max))throw new AssertionError("mixed slots");
    {
        var rescue=c.getDeclaredField("rescue");rescue.setAccessible(true);rescue.set(state,true);
        clear.invoke(state);
        add.invoke(state,recipe("waiting",Map.of("hot",1L,"gas",2L),"plate",false),3L);
        var make=recipe("make",Map.of("gas",1L),"hot",false);
        java.util.function.ToLongFunction<Object> enough=k->k.equals("gas")?9L:0L;
        java.util.function.ToLongFunction<Object> shortOne=k->k.equals("gas")?8L:0L;
        if((boolean)allow.invoke(state,make,3L,shortOne) || !(boolean)allow.invoke(state,make,3L,enough))
            throw new AssertionError("supply prior deficit");
        add.invoke(state,make,3L);
        if((boolean)allow.invoke(state,make,3L,enough))throw new AssertionError("duplicate");
        System.out.println("DEFICIT producer, reserved input and duplicate PASS");
    }
    System.out.println("BOUNDARY overflow reset physical reverse missing mixed PASS");
 }
 public static void main(String[] args)throws Exception{
    if(args[0].equals("observed")){checkReserve();boundaries();}
    for(var m:List.of("twoSlow","normal","reverse","shared","shortfall","partial","retry"))new Scenario().run(args[0].equals("observed"),m);
 }
}