package verify;

import java.util.*;
import org.cgse.core.*;

/** Alternate blocked and funded branches. Force multiple scans and window holes. */
public class Fanout extends Scenario {
    void run(String version,boolean reload){
        var recipes=new LinkedHashMap<String,GraphRecipe<String>>();
        var steps=new ArrayList<PlanStep>();
        var inputs=new LinkedHashMap<String,Long>();
        var stock=Map.of("ore",1L,"tool",1L,"rod",81L);
        recipes.put("slow",recipe("slow",Map.of("ore",1L),"intermediate",false));
        recipes.put("wait",recipe("wait",Map.of("intermediate",1L,"rod",1L),"plate",true));
        for(int i=0;i<80;i++){
            String id="free"+i;
            if(i%10==0){
                String next="link"+i;
                recipes.put(next,recipe(next,Map.of(i==0?"plate":"link"+(i-10),1L),next,i%20!=0));
            }
            recipes.put(id,recipe(id,Map.of("rod",1L),id,false));
            inputs.put(id,1L);
        }
        inputs.put("link70",1L);
        recipes.put("final",recipe("final",inputs,"result",false));
        for(String id:recipes.keySet())steps.add(new PlanStep.Batch(id,1L));
        var plan=new GraphPlan<>("result",1L,false,new PlanStep.Sequence(steps),recipes,stock,
                Map.of(),Map.of(),GraphPlan.Result.FEASIBLE,1L,0L);
        var rt=new GraphJobRuntime<>(plan,stock,Map.<String,Long>of(),Map.of(),GraphJobRuntime.Backend.JIT_GRAPH);
        for(tick=0;tick<2000&&!rt.finished();tick+=4){
            if(reload && (tick==40 || tick==396 || tick==408))rt=new GraphJobRuntime<>(rt.snapshot());
            if(tick==400 && rt.accept("intermediate",1,false)!=1)throw new AssertionError();
            rt.tick(this,tick,2);
            for(var e:returns.entrySet())if(rt.accept(e.getKey(),e.getValue(),false)!=e.getValue())throw new AssertionError();
            returns.clear();
        }
        long early=first.entrySet().stream().filter(e->e.getKey().startsWith("free")&&e.getValue()<400).count();
        System.out.printf("fanout %s reload=%s early=%d/80 end=%d %s%n",version,reload,early,tick-4,rt.state());
        if(!rt.finished()||delivered!=1||rt.held("rod")!=0||!recipes.keySet().equals(dispatched.keySet())
                ||dispatched.values().stream().anyMatch(n->n!=1)||first.get("wait")<400
                ||early!=((version.equals("v04")||version.equals("v05"))?80:0))throw new AssertionError(first.toString());
    }
    public static void main(String[] args){
        new Fanout().run(args[0],false);
        new Fanout().run(args[0],true);
    }
}
