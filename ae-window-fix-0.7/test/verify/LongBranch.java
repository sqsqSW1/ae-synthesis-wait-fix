package verify;
import java.util.*;
import org.cgse.core.*;
import local.aeopen.Latency;

/** Two historical durations above the old scoring cap, with one push per round. */
public class LongBranch extends Scenario {
    final Map<String,Integer> arrivals=new LinkedHashMap<>();
    public GraphJobRuntime.Outcome push(GraphRecipe<String> r,long n,Map<String,Long> in){
        var result=super.push(r,n,in);
        if(r.id().startsWith("line")){
            returns.remove(r.id());
            arrivals.put(r.id(),tick+(r.id().equals("line12")?600:300));
        }
        return result;
    }
    void test(String version){
        var recipes=new LinkedHashMap<String,GraphRecipe<String>>();
        var inputs=new LinkedHashMap<String,Long>(Map.of("plate",1L));
        var steps=new ArrayList<PlanStep>();
        var stock=Map.of("ore",1L,"tool",1L,"rod",13L);
        recipes.put("slow",recipe("slow",Map.of("ore",1L),"trigger",false));
        recipes.put("wait",recipe("wait",Map.of("trigger",1L),"plate",true));
        for(int i=0;i<13;i++){
            String id="line"+i;
            recipes.put(id,recipe(id,Map.of("rod",1L),id,false));
            inputs.put(id,1L);
            Latency t=new Latency();
            t.tick(0);
            if(version.equals("v07"))t.accepted(id,1,0);
            t.confirmed(Map.of(id,1L),Map.of(id,1L));
            t.tick(i==12?600:300);t.drained(id);
        }
        recipes.put("final",recipe("final",inputs,"result",false));
        for(String id:recipes.keySet())steps.add(new PlanStep.Batch(id,1));
        var plan=new GraphPlan<>("result",1L,false,new PlanStep.Sequence(steps),recipes,stock,
                Map.of(),Map.of(),GraphPlan.Result.FEASIBLE,1L,0L);
        var rt=new GraphJobRuntime<>(plan,stock,Map.<String,Long>of(),Map.of(),GraphJobRuntime.Backend.JIT_GRAPH);
        for(tick=0;tick<1200&&!rt.finished();tick+=4){
            if(tick==160 && rt.accept("trigger",1,false)!=1)throw new AssertionError();
            for(var e:arrivals.entrySet())if(e.getValue()==tick && rt.accept(e.getKey(),1,false)!=1)throw new AssertionError();
            rt.tick(this,tick,1);
            for(var e:returns.entrySet())if(rt.accept(e.getKey(),e.getValue(),false)!=e.getValue())throw new AssertionError();
            returns.clear();
        }
        System.out.printf("LONG %s firstSlow=%d firstMedium=%d end=%d%n",version,first.get("line12"),first.get("line0"),tick-4);
        if(!rt.finished()||delivered!=1||first.get("final")<arrivals.get("line12")||
           (first.get("line12")<first.get("line0"))!=version.equals("v07")||
           dispatched.size()!=recipes.size()||dispatched.values().stream().anyMatch(n->n!=1))throw new AssertionError(first.toString());
    }
    public static void main(String[] args){new LongBranch().test(args[0]);}
}
