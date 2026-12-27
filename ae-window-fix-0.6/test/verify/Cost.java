package verify;

import java.util.*;
import java.lang.management.ManagementFactory;
import org.cgse.core.*;

/** Same JIT_GRAPH workload in two separate JVMs. Time rt.tick only, exclude setup and accept(). */
public class Cost extends Scenario {
    static final int N=640, TICKS=100;
    static final com.sun.management.ThreadMXBean bean=
            (com.sun.management.ThreadMXBean)ManagementFactory.getThreadMXBean();
    static long bytes(){return bean.getThreadAllocatedBytes(Thread.currentThread().getId());}
    static GraphPlan<String> fixture(){
        var recipes=new LinkedHashMap<String,GraphRecipe<String>>();
        var steps=new ArrayList<PlanStep>();
        var stock=new HashMap<String,Long>();
        stock.put("ore",1L);stock.put("tool",1L);stock.put("dust",640L);
        recipes.put("slow",recipe("slow",Map.of("ore",1L),"intermediate",false));
        String prev="intermediate";
        for(int i=0;i<N;i++){
            String id="s"+i;
            recipes.put(id,recipe(id,Map.of(prev,1L,"dust",1L),id,i%6==0));
            prev=id;
        }
        for(var id:recipes.keySet())steps.add(new PlanStep.Batch(id,1));
        return new GraphPlan<>(prev,1L,false,new PlanStep.Sequence(steps),recipes,stock,
                Map.of(),Map.of(),GraphPlan.Result.FEASIBLE,1L,0L);
    }
    long[] sample(GraphPlan<String> plan,boolean active){
        var rt=new GraphJobRuntime<>(plan,Map.of("ore",1L,"tool",1L,"dust",640L),
                Map.<String,Long>of(),Map.of(),GraphJobRuntime.Backend.JIT_GRAPH);
        long elapsed=0,allocated=0,firstNs=0,maxNs=0,windowNs=0;
        for(int j=0;j<TICKS;j++){
            tick=j*4;
            if(active && j==1 && rt.accept("intermediate",1,false)!=1)throw new AssertionError();
            long b=bytes(),start=System.nanoTime();
            rt.tick(this,tick,2048);
            long used=System.nanoTime()-start;
            elapsed+=used;
            if(j==0)firstNs=used;
            if(j<=50){maxNs=Math.max(maxNs,used);windowNs+=used;}
            allocated+=bytes()-b;
            for(var e:returns.entrySet())if(rt.accept(e.getKey(),e.getValue(),false)!=e.getValue())throw new AssertionError();
            returns.clear();
        }
        if(dispatched.size()!=(active?TICKS:1))throw new AssertionError(dispatched.size());
        return new long[]{elapsed/TICKS,allocated/TICKS,firstNs,maxNs,windowNs};
    }
    public static void main(String[] args){
        var plan=fixture();
        for(boolean active:new boolean[]{false,true}){
            long[] time=new long[31],alloc=new long[31],first=new long[31],peak=new long[31],total=new long[31];
            for(int i=-15;i<time.length;i++){
                long[] s=new Cost().sample(plan,active);
                if(i>=0){time[i]=s[0];alloc[i]=s[1];first[i]=s[2];peak[i]=s[3];total[i]=s[4];}
            }
            Arrays.sort(first);Arrays.sort(peak);Arrays.sort(total);Arrays.sort(time);Arrays.sort(alloc);
            System.out.printf(Locale.ROOT,"BENCH %s active=%s median_ns=%d p90_ns=%d median_bytes=%d first_ns=%d peak_ns=%d ten_sec_ns=%d%n",
                    args[0],active,time[15],time[27],alloc[15],first[15],peak[15],total[15]);
        }
    }
}
