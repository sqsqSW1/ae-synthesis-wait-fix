package verify;

import java.util.*;
import org.cgse.core.*;

/** Real JIT_GRAPH with a delayed upstream and independent downstream work. */
public class Deep extends Scenario {
    void test(String version, int depth, boolean missing, boolean drip, int budget) {
        boolean wake=depth==180;
        delayed=!drip;
        partial=drip;
        retry=drip;
        int runs=drip?140:42;
        var recipes=new LinkedHashMap<String,GraphRecipe<String>>();
        var steps=new ArrayList<PlanStep>();
        var expected=new HashMap<String,Long>();
        recipes.put("slow",recipe("slow",Map.of("ore",1L),"intermediate",false));
        String previous="intermediate";
        for(int i=0;i<depth;i++){
            String id="chain"+i;
            var inputs=i==1?Map.of(previous,1L,"rod",1L):Map.of(previous,1L);
            recipes.put(id,recipe(id,inputs,id,i%2==0));
            previous=id;
        }
        recipes.put("parallel",recipe("parallel",Map.of("rod",1L),"powder",false));
        recipes.put("final",recipe("final",Map.of(previous,1L,"powder",(long)runs),"result",false));
        for(String id:recipes.keySet()){
            long n=id.equals("parallel")?runs:1;
            steps.add(new PlanStep.Batch(id,n));
            expected.put(id,n);
        }
        var stock=Map.of("ore",1L,"tool",1L,"rod",runs+1L);
        var plan=new GraphPlan<>("result",1L,false,new PlanStep.Sequence(steps),recipes,stock,
                Map.of(),Map.of(),GraphPlan.Result.FEASIBLE,1L,0L);
        var initial=new HashMap<>(stock); if(wake)initial.put("rod",1L);
        if(missing)initial.put("rod",(long)runs);
        var rt=new GraphJobRuntime<>(plan,initial,wake?Map.of("rod",42L):missing?Map.of("rod",1L):Map.<String,Long>of(),
                Map.of(),GraphJobRuntime.Backend.JIT_GRAPH);
        for(tick=0;tick<3000&&!rt.finished();tick+=4){
            if(tick==92 && wake && rt.accept("rod",42,false)!=42)throw new AssertionError();
            if(tick==400 && missing && rt.accept("rod",1,false)!=1)throw new AssertionError();
            if(tick==400 && rt.accept("intermediate",1,false)!=1)throw new AssertionError();
            if(tick==due && rt.accept("powder",runs,false)!=runs)throw new AssertionError();
            rt.tick(this,tick,budget);
            returns.forEach((k,v)->{if(rt.accept(k,v,false)!=v)throw new AssertionError(k);});
            returns.clear();
        }
        System.out.printf("deep %s depth=%d missing=%s drip=%s budget=%d parallel=%s final=%s end=%d %s%n",
                version,depth,missing,drip,budget,first.get("parallel"),first.get("final"),tick-4,rt.state());
        if(wake && (first.get("parallel")<92 || !version.equals("v05") && first.get("parallel")>112))throw new AssertionError("wake");
        if(!rt.finished()||delivered!=1||!expected.equals(dispatched)||rt.held("rod")!=0
                ||first.get("chain0")<400||first.get("final")<400||first.get("final")<due
                ||(first.get("parallel")<400)!=((version.equals("v07")||version.equals("v06"))&&!missing))
            throw new AssertionError(first+" "+dispatched);
    }
    public static void main(String[] args){
        new Deep().test(args[0],180,false,false,2048);
        new Deep().test(args[0],160,false,false,2048);
        new Deep().test(args[0],64,false,false,2048);
        if(args[0].equals("v03"))return;
        for(int depth:new int[]{2,5,24}){
            new Deep().test(args[0],depth,false,false,4096);
            new Deep().test(args[0],depth,true,false,1024);
            new Deep().test(args[0],depth,false,true,1);
        }
    }
}
