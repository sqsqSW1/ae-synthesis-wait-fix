package verify;

import java.util.*;
import org.cgse.core.*;

/** Short inventory on an independent input, competing claims, and tool reuse. */
public class Streaming extends Scenario {
    long early;

    public GraphJobRuntime.Outcome push(GraphRecipe<String> r,long n,Map<String,Long> in){
        if(in.containsKey("tool"))throw new AssertionError("reusable tool dispatched");
        if(r.id().equals("parallel") && !Objects.equals(in.get("component"),2*n))
            throw new AssertionError(in.toString());
        var result=super.push(r,n,in);
        if(result==GraphJobRuntime.Outcome.ACCEPTED && tick<400 && r.id().equals("parallel"))early+=n;
        return result;
    }
    void test(boolean updated,boolean cfg,boolean conflict,boolean reload,boolean drip,int held){
        partial=drip;retry=drip;
        var recipes=new LinkedHashMap<String,GraphRecipe<String>>();
        var expected=new HashMap<String,Long>();
        var steps=new ArrayList<PlanStep>();
        var stock=Map.of("ore",1L,"tool",1L,"component",conflict?321L:320L);
        for(var r:List.of(
                recipe("slow",Map.of("ore",1L),"intermediate",false),
                recipe("wait",conflict?Map.of("intermediate",1L,"component",1L):Map.of("intermediate",1L),"plate",true),
                recipe("parallel",Map.of("component",2L),"computer",cfg),
                recipe("final",Map.of("plate",1L,"computer",160L),"result",false))){
            recipes.put(r.id(),r);
            long n=r.id().equals("parallel")?160:1;
            steps.add(new PlanStep.Batch(r.id(),n));expected.put(r.id(),n);
        }
        var plan=new GraphPlan<>("result",1L,false,new PlanStep.Sequence(steps),recipes,stock,
                Map.of(),Map.of(),GraphPlan.Result.FEASIBLE,1L,0L);
        var initial=new HashMap<>(stock);
        initial.put("component",(long)held);
        long missing=stock.get("component")-held;
        var rt=new GraphJobRuntime<>(plan,initial,missing>0?Map.of("component",missing):Map.<String,Long>of(),
                Map.of(),GraphJobRuntime.Backend.JIT_GRAPH);
        for(tick=0;tick<2000&&!rt.finished();tick+=4){
            if(reload && tick==200)rt=new GraphJobRuntime<>(rt.snapshot());
            if(tick==400 && missing>0 && rt.accept("component",missing,false)!=missing)throw new AssertionError();
            if(tick==400 && rt.accept("intermediate",1,false)!=1)throw new AssertionError();
            rt.tick(this,tick,2048);
            for(var e:returns.entrySet())if(rt.accept(e.getKey(),e.getValue(),false)!=e.getValue())throw new AssertionError();
            returns.clear();
        }
        System.out.printf("stream updated=%s cfg=%s conflict=%s reload=%s drip=%s held=%d early=%d end=%d %s%n",
                updated,cfg,conflict,reload,drip,held,early,tick-4,rt.state());
        if(!rt.finished()||delivered!=1||!expected.equals(dispatched)||rt.held("component")!=0
                ||first.get("wait")<400||first.get("final")<400
                ||early!=(updated&&!conflict?held/2:0))throw new AssertionError(first+" "+dispatched);
    }
    void priority(boolean updated){
        var recipes=new LinkedHashMap<String,GraphRecipe<String>>();
        var steps=new ArrayList<PlanStep>();
        for(var r:List.of(recipe("slow",Map.of("ore",1L),"intermediate",false),
                recipe("wait",Map.of("intermediate",1L),"plate",true),
                recipe("short",Map.of("x",1L),"z",false),
                recipe("long",Map.of("y",1L),"a",false),
                recipe("next",Map.of("a",1L),"b",false),
                recipe("final",Map.of("plate",1L,"b",1L,"z",1L),"result",false))){
            recipes.put(r.id(),r);steps.add(new PlanStep.Batch(r.id(),1));
        }
        var stock=Map.of("ore",1L,"tool",1L,"x",1L,"y",1L);
        var plan=new GraphPlan<>("result",1L,false,new PlanStep.Sequence(steps),recipes,stock,
                Map.of(),Map.of(),GraphPlan.Result.FEASIBLE,1L,0L);
        var rt=new GraphJobRuntime<>(plan,stock,Map.<String,Long>of(),Map.of(),GraphJobRuntime.Backend.JIT_GRAPH);
        for(tick=0;tick<1000&&!rt.finished();tick+=4){
            if(tick==400 && rt.accept("intermediate",1,false)!=1)throw new AssertionError();
            rt.tick(this,tick,1);
            for(var e:returns.entrySet())if(rt.accept(e.getKey(),e.getValue(),false)!=e.getValue())throw new AssertionError();
            returns.clear();
        }
        System.out.println("priority updated="+updated+" "+first);
        if(!rt.finished()||delivered!=1||dispatched.size()!=6||dispatched.values().stream().anyMatch(n->n!=1)
                ||updated && first.get("long")>=first.get("short"))throw new AssertionError();
    }
    // Reproduce a still-unfinished producer before the consumer. Stock starts
    // empty and arrives in two waves. The 64 early runs must survive a snapshot.
    void waves(boolean updated,boolean reload){
        var recipes=new LinkedHashMap<String,GraphRecipe<String>>();
        var steps=new ArrayList<PlanStep>();
        var stock=Map.of("ore",1L,"tool",1L,"feed",192L);
        var consumer=new GraphRecipe<>("parallel","parallel",List.of(
                new GraphRecipe.Slot<>("component",1,0),
                new GraphRecipe.Slot<>("component",1,1),
                new GraphRecipe.Slot<>("tool",1,2,true,true)),Map.of("computer",1L,"tool",1L));
        for(var r:List.of(recipe("slow",Map.of("ore",1L),"intermediate",false),
                recipe("wait",Map.of("intermediate",1L),"plate",true),
                recipe("produce",Map.of("feed",1L,"plate",1L),"component",true),
                consumer,recipe("final",Map.of("computer",160L),"result",false))){
            recipes.put(r.id(),r);
            long n=switch(r.id()){case "parallel"->160;case "produce"->192;default->1;};
            steps.add(new PlanStep.Batch(r.id(),n));
        }
        recipes.put("wait",new GraphRecipe<>("wait","wait",List.of(
                new GraphRecipe.Slot<>("intermediate",1,0),
                new GraphRecipe.Slot<>("tool",1,1,true,true)),Map.of("plate",192L,"tool",1L)));
        var planned=new HashMap<>(stock);planned.put("component",128L);
        var plan=new GraphPlan<>("result",1L,false,new PlanStep.Sequence(steps),recipes,planned,
                Map.of(),Map.of(),GraphPlan.Result.FEASIBLE,1L,0L);
        var rt=new GraphJobRuntime<>(plan,stock,Map.of("component",128L),Map.of(),GraphJobRuntime.Backend.JIT_GRAPH);
        for(tick=0;tick<1500&&!rt.finished();tick+=4){
            if(tick==76 && rt.accept("component",128,false)!=128)throw new AssertionError();
            if(reload && tick==200)rt=new GraphJobRuntime<>(rt.snapshot());
            if(tick==400 && rt.accept("intermediate",1,false)!=1)throw new AssertionError();
            rt.tick(this,tick,2048);
            for(var e:returns.entrySet())if(rt.accept(e.getKey(),e.getValue(),false)!=e.getValue())throw new AssertionError();
            returns.clear();
        }
        System.out.println("waves updated="+updated+" reload="+reload+" early="+early+" "+first+" "+rt.state());
        if(!rt.finished()||delivered!=1||rt.held("component")!=0||early!=(updated?64:0)
                ||first.get("parallel")<76||first.get("produce")<400||first.get("final")<400
                ||!dispatched.equals(Map.of("slow",1L,"wait",1L,"produce",192L,"parallel",160L,"final",1L)))
            throw new AssertionError(dispatched.toString());
    }
    public static void main(String[] args){
        boolean updated=args[0].equals("v07")||args[0].equals("v06");
        for(boolean cfg:new boolean[]{false,true}){
            for(int held:new int[]{1,128,129})new Streaming().test(updated,cfg,false,false,false,held);
            new Streaming().test(updated,cfg,true,false,false,128);
            new Streaming().test(updated,cfg,false,true,true,128);
        }
        new Streaming().test(updated,true,false,false,false,320);
        new Streaming().priority(updated);
        new Streaming().waves(updated,false);
        new Streaming().waves(updated,true);
    }
}
