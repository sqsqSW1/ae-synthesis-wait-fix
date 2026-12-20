package org.cgse.core;

import static org.cgse.core.Fixture.*;
import dev.aewindow.*;
import java.util.*;
import org.cgse.core.GraphRecipe.Slot;

/** Regression cases for accounting and conservative fallbacks in real CGSE. */
final class SafetyCases {
    private final boolean patched;
    private int count;
    SafetyCases(boolean patched) { this.patched = patched; }

    void run() {
        cumulative(0);
        cumulative(1);
        rods(682);
        rods(681);
        repeat(false);
        repeat(true);
        seed();
        alternateReturn();
        serialOnly();
        nearLimit();
        providerReentry();
        if (patched) {
            proofLimits();
            partialPreflight();
            scanLimits();
            malformedOptions();
        }
        System.out.println("PASS safety=" + count + " patched=" + patched);
    }

    private void cumulative(long deficit) {
        // Two blocked consumers, and a third using two input slots for the same key.
        var p=plan(List.of(b("a",3), b("b",2), b("side",5), b("end",1)), List.of(
                gate("a","slow","p1","die",11), gate("b","stillMissing","p2","die",13),
                r("side","p3",1,"solder",3,"solder",4),
                r("end","target",1,"p1",3,"p2",2,"p3",5)));
        var stock=new HashMap<>(Map.of("slow",3L,"stillMissing",2L));
        if (deficit>0) stock.put("solder",deficit);
        Fixture f=new Fixture(p,stock);
        f.through(0,120,1);
        require(f.runs("side")== (patched?5-deficit:0), "combined reservations");
        require(f.job.held("solder")>=59, "reserved input lost");
        f.reload();
        if (deficit>0) f.receive("solder",deficit);
        f.receive("slow",3); f.receive("stillMissing",2); f.through(120,500,1); f.completed();
        require(f.refunds.equals(Map.of("die",1L)),"virtual token refund");
        count++;
    }

    private void rods(long have) {
        // Quantities from the published report. This is a reconstructed dependency graph.
        var plates = new GraphRecipe<>("plates","plates",List.of(new Slot<>("rhenium",2L,0),
                new Slot<>("config",1L,1,true,true)),Map.of("sheet",1L,"config",1L));
        var p=plan(List.of(b("plates",345),b("other",5),b("powder",42),b("end",1)),List.of(
                plates, r("other","blaze",1,"rod",128,"sheet",1),
                r("powder","dust",2,"rod",1), r("end","target",1,"dust",84,"blaze",5,"sheet",340)));
        var supply=new HashMap<>(Map.of("rhenium",690L));
        if (have<682) supply.put("rod",682-have);
        var f=new Fixture(p,supply);
        f.through(0,124,1024);
        long made=f.runs("powder");
        require(made==(patched?have-640:0) && f.job.held("rod")==have-made && f.job.held("rod")>=640,
                "reserved rods, powder="+made);
        f.reload();
        if (have<682) f.receive("rod",682-have);
        f.receive("rhenium",690); f.through(124,400,1024); f.completed();
        require(f.runs("other")==5 && f.received.get("dust")==84,"rod ledger");
        System.out.println("rods="+have+" reserved=640 early_powder_runs="+made+" final_dust=84 other_runs=5");
        count++;
    }

    private void repeat(boolean withToken) {
        var loop=new PlanStep.Repeat(new PlanStep.Sequence(List.of(b("take",1),b("make",1))),7);
        var first=withToken ? gate("take","raw","ingot","token",0) : r("take","ingot",1,"raw",1);
        var p=plan(List.of(b("gate",1),loop,b("shared",1),b("free",1),b("end",1)),List.of(
                gate("gate","slow","opened","die",0),first,r("make","wire",1,"ingot",1),
                r("shared","p",1,"raw",1),r("free","q",1,"x",1),
                r("end","target",1,"opened",1,"p",1,"q",1,"wire",7)));
        Fixture f=new Fixture(p,Map.of("slow",1L));
        f.through(0,140,4);
        require(f.runs("take")==0 && f.runs("make")==0 && f.runs("shared")==0,
                "borrowed through repeat keys "+f.pushes);
        require(f.runs("free")== (patched ? 1:0),"blocked unrelated repeat peer");
        f.reload(); f.receive("slow",1); f.through(144,800,4); f.completed();
        require(f.runs("take")==7 && f.runs("make")==7, "repeat count");
        count++;
    }

    private void seed() {
        var base=plan(List.of(b("gate",1),b("side",1),b("neutral",1),b("end",1)),List.of(
                gate("gate","slow","opened","die",0),r("side","p",1,"seed",1),
                r("neutral","q",1,"x",1),r("end","target",1,"opened",1,"p",1,"q",1)),
                Map.of("seed",1L));
        var protectedPlan=new GraphPlan<>("target",1,true,base.steps(),base.recipes(),base.initial(),
                Map.of("seed",1L),Map.of(),GraphPlan.Result.FEASIBLE,0,0);
        var f=new Fixture(protectedPlan,Map.of("slow",1L));
        f.through(0,100,4);
        require(f.runs("side")==0 && f.runs("neutral")== (patched?1:0), "seed was borrowed");
        f.receive("slow",1); f.through(100,500,4); f.completed();
        require(f.refunds.get("seed")==1,"seed obligation"); count++;
    }

    private void alternateReturn() {
        // The native engine switches to serial dispatch when it sees a variable return contract.
        var change=new GraphRecipe<>("change","change",List.of(new Slot<>("fresh",1L,0)),
                Map.of("part",1L,"tool",1L));
        var p=plan(List.of(b("gate",1),b("change",1),b("end",1)),List.of(
                gate("gate","slow","opened","die",0),change,r("end","target",1,"opened",1,"part",1)));
        var f=new Fixture(p,Map.of("slow",1L));
        f.variableReturn="change"; f.delay.put("change",24L);
        f.through(0,140,8);
        require(f.runs("change")==0 && f.job.held("fresh")==1,"return contract bypassed");
        require(f.preflights.getOrDefault("change",0)==(patched?1:0),"return fallback preflight");
        f.receive("slow",1); f.through(140,152,8); f.reload(); f.through(152,400,8); f.completed();
        require(f.runs("change")==1 && f.refunds.get("tool")==1,"return on reload");
        count++;
    }

    private void serialOnly() {
        var p=solder(145872).job.plan();
        var s=new JitGraphScheduler<>(p,p.steps(),true);
        require(s.poll(0,k->0L,k->0L).recipe().equals("gate"),"serial head");
        s.blocked("slow");
        require(s.poll(1,k->Long.MAX_VALUE,k->Long.MAX_VALUE)==null,"serial bypass"); count++;
    }

    private void nearLimit() {
        // Two runs would exceed the physical output room. No engine debit for run two.
        var p=plan(List.of(b("gate",1),b("fill",2),b("end",1)),List.of(
                gate("gate","slow","opened","die",0),r("fill","bulk",1,"raw",1),
                r("end","target",1,"opened",1,"bulk",2)),Map.of("bulk",Long.MAX_VALUE-1));
        var f=new Fixture(p,Map.of("slow",1L));
        f.through(0,100,8);
        require(f.runs("fill")== (patched?1:0) && f.job.held("bulk")==Long.MAX_VALUE-1+f.runs("fill"),
                "physical output capacity "+f.job.owned());
        require(f.job.held("raw")==2-f.runs("fill"),"debit for full output");
        f.job.cancel(); f.through(100,180,8);
        require(f.job.state()==GraphJobRuntime.State.CANCELLED && f.job.owned().isEmpty(),"capacity cancel");
        count++;
    }

    private void providerReentry() {
        var f=solder(145872); f.reenter=true; f.through(0,128,4);
        f.receive("slow",1); f.through(128,320,4); f.completed();
        require(f.runs("motor")==3 && f.pushes.size()==3,"nested tick dispatched twice"); count++;
    }

    @SuppressWarnings("unchecked")
    private static GraphRecipe<Object> generic(GraphRecipe<String> r) { return (GraphRecipe<Object>)(Object)r; }

    private void proofLimits() {
        Prefix prefix=new Prefix(Set.of());
        var huge=generic(r("huge","out",1,"x",Long.MAX_VALUE/2+1));
        prefix.include(huge,2);
        var side=generic(r("side","right",1,"x",1));
        require(prefix.check(1,b("side",1),side,k->Long.MAX_VALUE,false)==null,"overflowed floor");
        var slots=new ArrayList<Slot<Object>>();
        for(int i=0;i<129;i++) slots.add(new Slot<>("key"+i,1L,i));
        var oversized=new GraphRecipe<Object>("large","x",slots,Map.of("out",1L));
        require(!prefix.bounded(oversized),"oversized recipe");
        require(!prefix.protect(new PlanStep.Repeat(b("missing",1),Long.MAX_VALUE),Map.of()),"unknown recipe");
        require(!prefix.protect(new PlanStep.Sequence(Collections.nCopies(129,b("side",1))),
                Map.of("side",side)),"oversized region"); count++;
    }

    private void partialPreflight() {
        Prefix prefix=new Prefix(Set.of());
        prefix.include(generic(gate("a","slow","opened","token",1872)),1);
        var req=generic(r("side","part",1,"solder",48000));
        var c=prefix.check(1,b("side",3),req,k->145872,false);
        require(c!=null && c.affordable(k->145872)==3 && c.affordable(k->145871)==2 &&
                c.affordable(k->1871)==0,"candidate was not rechecked"); count++;
    }

    private void scanLimits() {
        var old=Settings.current;
        Settings.current=new Settings(true,8,1000000,5000000,16,false,true,false);
        try {
            var steps=new ArrayList<PlanStep>();
            var rs=new ArrayList<GraphRecipe<String>>();
            for(int i=0;i<18;i++) {
                steps.add(b("wait"+i,1));
                rs.add(gate("wait"+i,"slow","p"+i,"die",0));
            }
            steps.add(b("side",1)); rs.add(r("side","target",1,"raw",1));
            var f=new Fixture(plan(steps,rs),Map.of("slow",18L));
            f.through(0,140,4); require(f.runs("side")==0,"maxDistance exceeded");
            f.receive("slow",18); f.through(140,600,4); f.completed();
        } finally { Settings.current=old; }
        count++;
    }

    private void malformedOptions() {
        var p=new Properties();
        p.setProperty("serverMicros","-2"); p.setProperty("nodesPerTick","50000");
        require(Settings.read(p).serverNanos()==50000 && Settings.read(p).nodesPerTick()==1024,"clamping");
        p.setProperty("trace","treu");
        try { Settings.read(p); throw new AssertionError("bad flag accepted"); }
        catch (IllegalArgumentException expected) { /* invalid settings fail closed */ }
        count++;
    }
}
