package validation;

import java.util.*;
import org.cgse.core.*;
import dev.aewindow.AEWindowFix;
import dev.aewindow.Settings;
import dev.aewindow.TickBudget;
import net.minecraftforge.event.TickEvent;

public final class ForgeProbe {
    private static boolean mixed(String className) throws ClassNotFoundException {
        Class<?> type = Class.forName(className, false, ForgeProbe.class.getClassLoader());
        return Arrays.stream(type.getDeclaredMethods()).anyMatch(m -> m.getName().contains("aewindow$"));
    }
    public static void run() throws Exception {
        System.out.println("[WindowProbe] entered production Forge GAME layer");
        String mode = System.getProperty("probe.mode");
        boolean enabled = "enabled".equals(mode);
        boolean absent = "absent".equals(mode);
        boolean installed = !absent && !"jvm-off".equals(mode);
        if (!absent) {
            new AEWindowFix();
            if (Settings.current.enabled() != enabled) throw new AssertionError("config mismatch " + mode);
        }
        if (!absent && !"invalid".equals(mode)) {
            // Call the production handlers directly, without a running game server.
            for (int i=0; i<2; i++) {
                AEWindowFix.onTick(new TickEvent.ServerTickEvent(TickEvent.Phase.START, () -> true, null));
                AEWindowFix.onTick(new TickEvent.ServerTickEvent(TickEvent.Phase.END, () -> true, null));
            }
            if (TickBudget.current(0).tpsMilli() <= 0) throw new AssertionError("tick handler inactive");
            System.out.println("[WindowProbe] PASS simulated server tick handlers");
        }
        HintProbe.run(enabled);
        for (String type : List.of("org.cgse.core.JitGraphScheduler", "org.cgse.core.GraphJobRuntime",
                "org.cgse.core.JitPoolTiming", "org.gtlcore.gtlcore.integration.ae2.graph.GraphCpuController",
                "org.cgse.core.JitGraphScheduler$Window", "org.cgse.core.JitOrderedRegion",
                "org.cgse.core.JitGraphScheduler$Group")) {
            boolean applied = mixed(type);
            System.out.println("[WindowProbe] " + type + " transformed=" + applied);
            if (applied != installed) throw new AssertionError("Installation mismatch " + type);
        }
        Map<String, GraphRecipe<String>> recipes = new LinkedHashMap<>();
        recipes.put("gate", new GraphRecipe<>("gate","gate",List.of(new GraphRecipe.Slot<>("die",1L,0,true,true),
            new GraphRecipe.Slot<>("slow",1L,1),new GraphRecipe.Slot<>("solder",1872L,2)),Map.of("ready",1L,"die",1L)));
        recipes.put("motor", new GraphRecipe<>("motor","motor",List.of(new GraphRecipe.Slot<>("solder",48000L)),Map.of("motor",1L)));
        recipes.put("finish", new GraphRecipe<>("finish","finish",List.of(new GraphRecipe.Slot<>("ready",1L),new GraphRecipe.Slot<>("motor",3L)),Map.of("target",1L)));
        var steps = new PlanStep.Sequence(List.of(new PlanStep.Batch("gate",1),new PlanStep.Batch("motor",3),new PlanStep.Batch("finish",1)));
        var plan = new GraphPlan<>("target",1,false,steps,recipes,Map.of("die",1L,"solder",145872L,"slow",1L),Map.of(),Map.of(),GraphPlan.Result.FEASIBLE,0,0);
        var job = new GraphJobRuntime<>(plan,Map.of("die",1L,"solder",145871L),Map.of("slow",1L,"solder",1L),Map.of(),GraphJobRuntime.Backend.JIT_GRAPH);
        long[] delivered = {0};
        var machine = new GraphJobRuntime.Adapter<String>() {
            public long capacity(GraphRecipe<String> r,long n) {return n;}
            public GraphJobRuntime.Outcome push(GraphRecipe<String> r,long n,Map<String,Long> inputs) {
                System.out.println("[WindowProbe] accepted "+r.id()+" x"+n);
                r.executionOutputs().forEach((k,q)->{if(job.accept(k,q*n,false)!=q*n) throw new AssertionError(k);});
                return GraphJobRuntime.Outcome.ACCEPTED;
            }
            public long deliver(String k,long n) {delivered[0]+=n;return n;}
            public long refund(String k,long n) {return n;}
        };
        for (long t=0;t<100;t+=4) job.tick(machine,t,1024);
        long started = job.committedRuns().getOrDefault("motor",0L);
        if (started != (enabled ? 2 : 0)) throw new AssertionError("partial="+started+" "+job.reason());
        job.accept("solder",1,false);
        job.accept("slow",1,false);
        for (long t=100;t<300&&!job.finished();t+=4) job.tick(machine,t,1024);
        if(job.state()!=GraphJobRuntime.State.COMPLETED || delivered[0]!=1 || job.committedRuns().get("motor")!=3) throw new AssertionError("final "+job.state());
        NbtProbe.run(mode);
        System.out.println("[WindowProbe] PASS mode="+mode+" early="+started+" totalMotor=3 delivered=1 state="+job.state());
    }
}
