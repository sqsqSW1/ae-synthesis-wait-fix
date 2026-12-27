package verify;
import org.cgse.core.*;
import java.util.*;

/** Broad startup fixture with 480 ready branches behind one long dependency. */
public class Burst extends Scenario {
    static final int N=480;
    static GraphPlan<String> fixture(){
        var recipes=new LinkedHashMap<String,GraphRecipe<String>>();
        var steps=new ArrayList<PlanStep>();
        var inputs=new LinkedHashMap<String,Long>();
        recipes.put("slow",recipe("slow",Map.of("ore",1L),"intermediate",false));
        recipes.put("wait",recipe("wait",Map.of("intermediate",1L),"plate",true));
        inputs.put("plate",1L);
        for(int i=0;i<N;i++){
            var id="piece"+i;
            recipes.put(id,recipe(id,Map.of("rod",1L),id,false));
            inputs.put(id,1L);
        }
        recipes.put("final",recipe("final",inputs,"result",false));
        for(String id:recipes.keySet())steps.add(new PlanStep.Batch(id,1));
        return new GraphPlan<>("result",1L,false,new PlanStep.Sequence(steps),recipes,stock(),Map.of(),Map.of(),GraphPlan.Result.FEASIBLE,1L,0L);
    }
    static Map<String,Long> stock(){return Map.of("ore",1L,"tool",1L,"rod",(long)N);}
    long[] sample(GraphPlan<String> plan,boolean reload){
        var rt=new GraphJobRuntime<>(plan,stock(),Map.<String,Long>of(),Map.of(),GraphJobRuntime.Backend.JIT_GRAPH);
        long firstNs=0,maxNs=0,totalNs=0,early=0,t50=-1,bytes=0;
        for(tick=0;tick<1200&&!rt.finished();tick+=4){
            if(tick==400 && rt.accept("intermediate",1,false)!=1)throw new AssertionError();
            if(reload && tick==16)rt=new GraphJobRuntime<>(rt.snapshot());
            long alloc=Cost.bytes(),start=System.nanoTime();
            rt.tick(this,tick,2048);
            long ns=System.nanoTime()-start;
            if(tick==0)firstNs=ns;
            if(tick<=200){
                totalNs+=ns;maxNs=Math.max(maxNs,ns);bytes+=Cost.bytes()-alloc;
                early=dispatched.size()-1;
                if(early>=N/2 && t50<0)t50=tick;
            }
            for(var e:returns.entrySet())if(rt.accept(e.getKey(),e.getValue(),false)!=e.getValue())throw new AssertionError();
            returns.clear();
        }
        if(delivered!=1||!rt.finished()||dispatched.size()!=N+3||rt.held("rod")!=0||
                dispatched.values().stream().anyMatch(n->n!=1)||first.get("wait")<400||first.get("final")<400)
            throw new AssertionError("burst "+dispatched.size()+" "+rt.state());
        return new long[]{firstNs,maxNs,totalNs,early,t50,tick-4,bytes};
    }
    public static void main(String[] args){
        var plan=fixture();
        new Burst().sample(plan,true);
        long[][] all=new long[7][31];
        for(int i=-15;i<31;i++){
            long[] sample=new Burst().sample(plan,false);
            if(i>=0)for(int j=0;j<all.length;j++)all[j][i]=sample[j];
        }
        for(long[] a:all)Arrays.sort(a);
        System.out.printf("BENCH %s burst first_ns=%d peak_ns=%d ten_sec_ns=%d early=%d half_tick=%d end=%d bytes=%d%n",
                args[0],all[0][15],all[1][15],all[2][15],all[3][15],all[4][15],all[5][15],all[6][15]);
        if(all[3][15]!=N)throw new AssertionError("slow burst");
    }
}
