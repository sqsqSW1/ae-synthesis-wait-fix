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
    boolean shared=mode.equals("shared"),reverse=mode.equals("reverse");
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
    var rt=new GraphJobRuntime<>(plan,stock,Map.of(),Map.of(),GraphJobRuntime.Backend.JIT_GRAPH);
    for(tick=0;tick<1200&&!rt.finished();tick+=4){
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
        (first.get("parallel")<400)!=(patched&&!shared))throw new AssertionError(mode);
 }
 public static void main(String[] args){
    for(var m:List.of("twoSlow","normal","reverse","shared","partial","retry"))new Scenario().run(args[0].equals("observed"),m);
 }
}