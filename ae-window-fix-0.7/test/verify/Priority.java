package verify;
import java.util.*;
import org.cgse.core.*;
import local.aeopen.Latency;

/** Ample stock, budget one. Only priority should affect the order. */
public class Priority extends Scenario {
    void test(boolean v6,boolean many){
        delayed=!many;
        var recipes=new LinkedHashMap<String,GraphRecipe<String>>();
        var stock=new HashMap<String,Long>();
        stock.put("ore",1L);stock.put("tool",1L);stock.put("rod",42L);
        var steps=new ArrayList<PlanStep>();
        var finalIn=new LinkedHashMap<String,Long>();
        recipes.put("slow",recipe("slow",Map.of("ore",1L),"trigger",false));
        recipes.put("wait",recipe("wait",Map.of("trigger",1L),"plate",true));
        finalIn.put("plate",1L);
        for(int i=0;i<8;i++){
            String id="other"+i;
            stock.put("f"+i,1L);
            recipes.put(id,recipe(id,Map.of("f"+i,1L),id,false));
            if(many){
                recipes.put(id+"end",recipe(id+"end",Map.of(id,1L),id+"end",false));
                finalIn.put(id+"end",1L);
            }else finalIn.put(id,1L);
        }
        recipes.put("parallel",recipe("parallel",Map.of("rod",1L),many?"hub":"powder",false));
        if(many)for(int i=0;i<3;i++){
            String name="child"+i;
            recipes.put(name,recipe(name,Map.of("hub",14L),name,false));finalIn.put(name,1L);
        }else finalIn.put("powder",42L);
        recipes.put("final",recipe("final",finalIn,"result",false));
        for(var id:recipes.keySet())steps.add(new PlanStep.Batch(id,id.equals("parallel")?42:1));
        var plan=new GraphPlan<>("result",1L,false,new PlanStep.Sequence(steps),recipes,stock,
                Map.of(),Map.of(),GraphPlan.Result.FEASIBLE,1L,0L);
        var rt=new GraphJobRuntime<>(plan,stock,Map.<String,Long>of(),Map.of(),GraphJobRuntime.Backend.JIT_GRAPH);
        for(tick=0;tick<1200&&!rt.finished();tick+=4){
            if(tick==160 && rt.accept("trigger",1,false)!=1)throw new AssertionError();
            if(tick==due && rt.accept("powder",42,false)!=42)throw new AssertionError();
            rt.tick(this,tick,1);
            for(var e:returns.entrySet())if(rt.accept(e.getKey(),e.getValue(),false)!=e.getValue())throw new AssertionError();
            returns.clear();
        }
        System.out.printf("RANK v6=%s fanout=%s firstCritical=%s firstOther=%s end=%d delivered=%d%n",
                v6,many,first.get("parallel"),first.get("other0"),tick-4,delivered);
        if(!rt.finished()||delivered!=1||!dispatched.keySet().equals(recipes.keySet())||
                first.get("wait")<160||first.get("final")<due||
                v6 && first.get("parallel")>=first.get("other0"))throw new AssertionError(first.toString());
        dispatched.forEach((id,n)->{if(n!=(id.equals("parallel")?42:1))throw new AssertionError(id);});
    }
    public static void main(String[] args){
        boolean v6=!args[0].equals("v05");
        new Scenario().run(true,"twoSlow");
        if(v6){
            System.out.println("HISTORY powder="+Latency.estimate("powder"));
            if(Latency.estimate("powder")<240)throw new AssertionError("no measured return");
            Latency t=new Latency();
            var out=Map.of("overlap",1L);
            t.tick(120);t.confirmed(out,out);t.confirmed(out,out);
            t.tick(400);t.drained("overlap");
            if(Latency.estimate("overlap")!=0)throw new AssertionError();
        }
        if(args[0].equals("v07")){
            if(Latency.estimate("powder","parallel",42)<240 ||
                    Latency.estimate("powder","different",42)!=0)throw new AssertionError("recipe binding");
            Latency t=new Latency();
            var out=Map.of("fluid",10L);
            t.tick(8);t.accepted("fluidRecipe",1,8);t.confirmed(out,out);
            t.tick(28);t.drained("fluid");
            t.tick(32);t.accepted("fluidRecipe",128,32);t.confirmed(out,out);
            t.tick(732);t.drained("fluid");
            if(Latency.estimate("fluid","fluidRecipe",1)!=20 ||
               Latency.estimate("fluid","fluidRecipe",128)!=700)throw new AssertionError("bins");
            System.out.println("BUCKET small=20 large=700 otherRecipe=0 PASS");
        }
        new Priority().test(v6,false);
        new Priority().test(v6,true);
    }
}
