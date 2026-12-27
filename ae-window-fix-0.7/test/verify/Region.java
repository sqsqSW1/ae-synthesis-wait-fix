package verify;

import java.util.*;
import org.cgse.core.*;

public class Region extends Scenario {
    void test(String version,boolean config,boolean reload){
        var recipes=new LinkedHashMap<String,GraphRecipe<String>>();
        var stock=Map.of("ore",1L,"tool",1L,"rod",42L,"copper",17L);
        for(var r:List.of(
                recipe("slow",Map.of("ore",1L),"intermediate",false),
                recipe("wait",Map.of("intermediate",1L),"plate",true),
                recipe("a",Map.of("copper",1L),"wire",config),
                recipe("b",Map.of("wire",1L),"coil",false),
                recipe("shared",Map.of("copper",1L),"foil",false),
                recipe("parallel",Map.of("rod",1L),"powder",false),
                recipe("final",Map.of("plate",1L,"coil",16L,"powder",42L,"foil",1L),"result",false)))
            recipes.put(r.id(),r);
        var body=new PlanStep.Sequence(List.of(new PlanStep.Batch("a",1),new PlanStep.Batch("b",1)));
        var steps=new PlanStep.Sequence(List.of(new PlanStep.Batch("slow",1),new PlanStep.Batch("wait",1),
                new PlanStep.Repeat(body,16),new PlanStep.Batch("shared",1),
                new PlanStep.Batch("parallel",42),new PlanStep.Batch("final",1)));
        var plan=new GraphPlan<>("result",1L,false,steps,recipes,stock,Map.of(),Map.of(),GraphPlan.Result.FEASIBLE,1L,0L);
        var rt=new GraphJobRuntime<>(plan,stock,Map.<String,Long>of(),Map.of(),GraphJobRuntime.Backend.JIT_GRAPH);
        delayed=true;
        for(tick=0;tick<2000&&!rt.finished();tick+=4){
            if(reload && tick==200)rt=new GraphJobRuntime<>(rt.snapshot());
            if(tick==400 && rt.accept("intermediate",1,false)!=1)throw new AssertionError();
            if(tick==due && rt.accept("powder",42,false)!=42)throw new AssertionError();
            rt.tick(this,tick,2048);
            for(var e:returns.entrySet())if(rt.accept(e.getKey(),e.getValue(),false)!=e.getValue())throw new AssertionError();
            returns.clear();
        }
        System.out.println("region "+version+" config="+config+" reload="+reload+" "+first+" end="+(tick-4)+" "+rt.state());
        if(!rt.finished()||delivered!=1||rt.held("rod")!=0||rt.held("copper")!=0
                ||!dispatched.equals(Map.of("slow",1L,"wait",1L,"a",16L,"b",16L,"parallel",42L,"shared",1L,"final",1L))
                ||(first.get("shared")<400)!=version.equals("v07")||first.get("a")<400||first.get("final")<due
                ||(first.get("parallel")<400)!=(version.equals("v07")||version.equals("v06")))throw new AssertionError(first.toString());
    }
    public static void main(String[] args){
        for(boolean cfg:new boolean[]{false,true})for(boolean reload:new boolean[]{false,true})
            new Region().test(args[0],cfg,reload);
    }
}
