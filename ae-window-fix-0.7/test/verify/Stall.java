package verify;
import java.util.*;
import org.cgse.core.*;
import local.aeopen.Latency;

/** 16 ready branches share a gas with a blocked repeat. Keep the full
 * repeat funded through snapshot restoration and a shortfall. */
public class Stall extends Scenario {
    void test(String version,boolean shortOne,boolean cfg,boolean reload){
        var recipes=new LinkedHashMap<String,GraphRecipe<String>>();
        var steps=new ArrayList<PlanStep>();
        var stock=new HashMap<String,Long>(Map.of("ore",1L,"tool",1L,"gas",160L+16*25));
        var inputs=new LinkedHashMap<String,Long>(Map.of("plate",1L,"coil",16L));
        for(var r:List.of(recipe("slow",Map.of("ore",1L),"intermediate",false),
                recipe("wait",Map.of("intermediate",1L),"plate",true),
                recipe("a",Map.of("gas",10L),"wire",cfg),
                recipe("b",Map.of("wire",1L),"coil",false)))recipes.put(r.id(),r);
        steps.add(new PlanStep.Batch("slow",1));
        steps.add(new PlanStep.Batch("wait",1));
        steps.add(new PlanStep.Repeat(new PlanStep.Sequence(List.of(
                new PlanStep.Batch("a",1),new PlanStep.Batch("b",1))),16));
        for(int i=0;i<16;i++){
            String id="hot"+i;
            stock.put("dust"+i,1L);
            recipes.put(id,recipe(id,Map.of("gas",25L,"dust"+i,1L),id,false));
            inputs.put(id,1L);
            steps.add(new PlanStep.Batch(id,1));
        }
        recipes.put("final",recipe("final",inputs,"result",false));
        steps.add(new PlanStep.Batch("final",1));
        var plan=new GraphPlan<>("result",1L,false,new PlanStep.Sequence(steps),recipes,stock,
                Map.of(),Map.of(),GraphPlan.Result.FEASIBLE,1L,0L);
        var initial=new HashMap<>(stock);
        if(shortOne)initial.put("gas",559L);
        var rt=new GraphJobRuntime<>(plan,initial,shortOne?Map.of("gas",1L):Map.<String,Long>of(),
                Map.of(),GraphJobRuntime.Backend.JIT_GRAPH);
        for(tick=0;tick<1400&&!rt.finished();tick+=4){
            if(reload && tick==124)rt=new GraphJobRuntime<>(rt.snapshot());
            if(tick==300){
                if(shortOne && rt.accept("gas",1,false)!=1)throw new AssertionError();
                if(rt.accept("intermediate",1,false)!=1)throw new AssertionError();
            }
            rt.tick(this,tick,2048);
            if(tick<300 && rt.held("gas")<160)throw new AssertionError("gas stolen");
            for(var e:returns.entrySet())if(rt.accept(e.getKey(),e.getValue(),false)!=e.getValue())throw new AssertionError();
            returns.clear();
        }
        var times=first.entrySet().stream().filter(e->e.getKey().startsWith("hot")).mapToInt(Map.Entry::getValue);
        var early=times.filter(t->t<300).summaryStatistics();
        System.out.printf("STALL %s short=%s cfg=%s reload=%s early=%d first=%d end=%d%n",
            version,shortOne,cfg,reload,early.getCount(),first.get("hot0"),tick-4);
        if(!rt.finished()||delivered!=1||rt.held("gas")!=0||first.get("wait")<300
            ||!dispatched.keySet().equals(recipes.keySet())||first.get("a")<300
            ||early.getCount()!=(version.equals("v07")?(shortOne?15:16):0)
            ||early.getMax()>64)throw new AssertionError(first.toString());
        dispatched.forEach((k,v)->{if(v!=((k.equals("a")||k.equals("b"))?16:1))throw new AssertionError(k);});
    }
    public static void main(String[] args){
        for(boolean shortOne:List.of(false,true))for(boolean cfg:List.of(false,true))
            for(boolean reload:List.of(false,true))new Stall().test(args[0],shortOne,cfg,reload);
    }
}
