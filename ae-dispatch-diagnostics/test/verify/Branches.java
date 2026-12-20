package verify;
import java.util.*;
import org.cgse.core.*;
import local.aediag.Trace;

/** Two branches. A is waiting for Re. B can make powder immediately.
 *  The final recipe consumes A+B. The configuration variant adds a reusable slot to A.
 */
final class Branches implements GraphJobRuntime.Adapter<String>{
    private final Map<String,Long> returns=new LinkedHashMap<>();
    private final List<String> accepted=new ArrayList<>();
    private final boolean observe;
    Branches(boolean observe){this.observe=observe;}
    public long capacity(GraphRecipe<String> r,long n){
        if(observe)Trace.offer(r,n,n,"");
        return n;
    }
    public GraphJobRuntime.Outcome push(GraphRecipe<String> r,long n,Map<String,Long> in){
        accepted.add(r.id()+"x"+n);
        r.executionOutputs().forEach((k,v)->returns.merge(k,v*n,Long::sum));
        if(observe)Trace.push(r,n,GraphJobRuntime.Outcome.ACCEPTED,"");
        return GraphJobRuntime.Outcome.ACCEPTED;
    }
    public long deliver(String key,long n){return n;}
    public long refund(String key,long n){return n;}
    String run(boolean config){
        var inputs=new ArrayList<GraphRecipe.Slot<String>>();
        inputs.add(new GraphRecipe.Slot<>("rhenium",2,0));
        if(config)inputs.add(new GraphRecipe.Slot<>("virtual",1,1,true,true));
        var a=new GraphRecipe<>("metal","A",inputs,config?Map.of("plate",1L,"virtual",1L):Map.of("plate",1L));
        var b=new GraphRecipe<>("powder","B",List.of(new GraphRecipe.Slot<>("rod",1)),Map.of("minecraft:blaze_powder",2L));
        var c=new GraphRecipe<>("product","C",List.of(new GraphRecipe.Slot<>("plate",1),new GraphRecipe.Slot<>("minecraft:blaze_powder",84)),Map.of("sample:result",1L));
        var steps=new PlanStep.Sequence(List.of(new PlanStep.Batch("metal",1),new PlanStep.Batch("powder",42),new PlanStep.Batch("product",1)));
        Map<String,Long> stock=new LinkedHashMap<>(Map.of("rod",42L));
        if(config)stock.put("virtual",1L);
        var required=new LinkedHashMap<>(stock);required.put("rhenium",2L);
        var plan=new GraphPlan<>("sample:result",1L,false,steps,Map.of(a.id(),a,b.id(),b,c.id(),c),required,Map.of(),Map.of(),GraphPlan.Result.FEASIBLE,1L,0L);
        var rt=new GraphJobRuntime<>(plan,stock,Map.of("rhenium",2L),Map.of(),GraphJobRuntime.Backend.JIT_GRAPH);
        boolean early=false;
        for(int i=0;i<400 && !rt.finished();i+=4){
            if(i==100){
                early=accepted.contains("powderx42");
                if(rt.accept("rhenium",2,false)!=2)throw new AssertionError();
            }
            rt.tick(this,i,4096);
            for(var e:returns.entrySet())if(rt.accept(e.getKey(),e.getValue(),false)!=e.getValue())throw new AssertionError();
            returns.clear();
        }
        if(!rt.finished()||rt.dispatches()!=3||rt.held("rod")!=0||rt.held("rhenium")!=0||config==early)throw new AssertionError(rt.state()+" "+accepted);
        String summary="config="+config+" earlyPowder="+early+" accepted="+accepted+" status="+rt.state();
        System.out.println(summary);
        return summary;
    }
}
