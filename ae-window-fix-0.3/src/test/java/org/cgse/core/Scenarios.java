package org.cgse.core;

import static org.cgse.core.Fixture.*;
import java.util.*;
import dev.aewindow.*;
import org.cgse.core.GraphJobRuntime.State;
import org.cgse.core.GraphRecipe.Slot;

final class Scenarios {
    private final boolean patched;
    private int checks;

    Scenarios(boolean patched) { this.patched = patched; }

    void run() {
        for (long owned : new long[] {2300880L,145872,145871,97872,49872,49871,1872,0}) threshold(owned);
        rejectAndRetry();
        providerSplit();
        reloadAndCancel();
        stalePreflight();
        ambiguity(false);
        ambiguity(true);
        replan();
        realDependency();
        protection();
        queueHoles();
        ordinary();
        if (patched) {
            itemHint();
            timing();
            guard();
            offByConfig();
        }
        System.out.println("PASS scenarios=" + checks + " patched=" + patched);
    }

    private void threshold(long stock) {
        Fixture f = solder(stock);
        f.through(0,160,1024);
        long expected = patched ? Math.min(3,Math.max(0,stock-1872)/48000) : 0;
        require(f.runs("motor") == expected, "solder=" + stock + " got " + f.runs("motor") + " expected " + expected);
        require(f.job.held("solder") >= Math.min(1872,stock), "prefix stolen");
        if (stock < 145872) f.receive("solder",145872-stock);
        f.through(160,240,1024);
        require(f.runs("motor") == (patched ? 3 : 0), "partial did not resume on supply");
        f.receive("slow",1);
        f.through(240,400,1024);
        f.completed();
        System.out.println("solder=" + stock + " early=" + expected + " total=" + f.runs("motor") + " target=1");
        checks++;
    }

    private void rejectAndRetry() {
        Fixture f = solder(145872);
        f.busyUntil.put("motor",60L);
        f.refusals.put("motor",2);
        f.through(0,60,1024);
        require(f.runs("motor")==0 && f.job.held("solder")==145872, "busy must not debit");
        require(f.preflights.getOrDefault("motor",0) <= 8, "hot polling a busy provider");
        f.through(60,220,1024);
        require(f.runs("motor")== (patched?3:0), "provider retry");
        f.receive("slow",1);
        f.through(220,500,1024);
        f.completed();
        require(f.job.rejections()==2, "provider refusal count");
        checks++;
    }

    private void providerSplit() {
        Fixture f=solder(145872);
        f.cap.put("motor",1L);
        f.delay.put("motor",28L);
        f.captureHandoff=true;
        for (int i=0;i<160;i+=4) {
            f.step(i,1);
            if (f.runs("motor")==1) {f.reload(); break;}
        }
        f.receive("slow",1);
        f.through(164,600,1);
        f.completed();
        require(f.pushes.stream().filter(p->p.id().equals("motor")).count()==3, "lost partial grant");
        var inDoubt = new GraphJobRuntime<>(f.during);
        require(inDoubt.state()==State.NEEDS_ATTENTION && inDoubt.tick(f,601,10)==0,"reload of prepared grant");
        checks++;
    }

    private void reloadAndCancel() {
        Fixture f=solder(145871);
        f.through(0,120,4);
        f.job.suspend(true);
        f.reload();
        f.receive("solder",1);
        f.through(120,180,4);
        require(f.runs("motor")==(patched ? 2:0),"dispatched while suspended");
        f.job.suspend(false);
        f.through(180,240,4);
        f.job.cancel(); f.reload(); f.through(240,400,4);
        require(f.job.state()==State.CANCELLED && f.job.owned().isEmpty() && f.delivered.isEmpty(),"cancel incomplete");
        require(f.refunds.get("solder")== (patched ? 1872 : 145872) && f.refunds.getOrDefault("right",0L)==(patched?3:0),"cancel ledger");
        Fixture during=solder(145872);
        during.cancelInPush=true; during.through(0,100,4);
        if (!during.job.finished()) {during.receive("slow",1);during.through(100,220,4);}
        require(during.job.state()==State.CANCELLED && during.runs("motor")==3 && during.delivered.isEmpty(),"cancel in push");
        checks+=2;
    }

    private void stalePreflight() {
        Fixture f=solder(145872);
        f.stallInCapacity=true;
        if(!patched) f.receive("slow",1);
        f.through(0,100,4);
        require(f.job.suspended() && f.runs("motor")==0 && f.job.held("solder")>=144000,"stale capacity spent inventory");
        f.stallInCapacity=false; f.job.suspend(false);
        if(patched) f.receive("slow",1);
        f.through(100,300,4);
        f.completed(); checks++;
    }

    private void ambiguity(boolean thrown) {
        Fixture f=solder(145872);
        f.uncertain=!thrown; f.thrown=thrown;
        if(!patched) f.receive("slow",1);
        f.through(0,100,4);
        require(f.job.state()==State.NEEDS_ATTENTION && f.runs("motor")==0,"ambiguous handoff");
        int calls=f.preflights.get("motor");
        f.reload();
        f.through(100,200,4);
        require(f.preflights.get("motor")==calls && f.job.state()==State.NEEDS_ATTENTION,"duplicate uncertain grant");
        checks++;
    }

    private void replan() {
        Fixture f=solder(145872);
        var checkpoint=f.job.beginReplan();
        f.through(0,40,4);
        require(f.pushes.isEmpty(),"dispatch during replan");
        require(f.job.replaceSuffix(checkpoint.epoch(),f.job.plan(),Map.of(),Map.of()),"replace suffix");
        f.through(40,120,4);
        f.receive("slow",1);
        f.through(120,400,4);
        f.completed(); checks++;
    }

    private void realDependency() {
        var p=plan(List.of(b("gate",1),b("downstream",2),b("join",1)),
                List.of(gate("gate","slow","feed","die",0),
                        r("downstream","part",1,"feed",1),r("join","target",1,"part",2)));
        Fixture f=new Fixture(p,Map.of("slow",1L));
        f.through(0,100,64);
        require(f.job.held("feed")==1 && f.runs("downstream")==0,"crossed a producer dependency");
        f.receive("slow",1);
        f.through(100,220,64); f.completed(); checks++;
    }

    private void protection() {
        var fixed = new GraphRecipe<>("fixed","fixed",List.of(new Slot<>("mold",1L,0,true,false),
                new Slot<>("wire",1L,1)),Map.of("piece",1L));
        var cycle = new GraphRecipe<>("cycle","cycle",List.of(new Slot<>("cat",1L,0),new Slot<>("fuel",1L,1)),
                Map.of("cat",1L,"other",1L));
        var p=plan(List.of(b("gate",1),b("fixed",1),b("cycle",1),b("far",1),b("join",1)),
                List.of(gate("gate","slow","left","die",0),fixed,cycle,r("far","right",1,"raw",1),
                        r("join","target",1,"left",1,"right",1,"piece",1,"other",1)));
        Fixture f=new Fixture(p,Map.of("slow",1L));
        f.through(0,120,4);
        require(f.runs("fixed")==0 && f.runs("cycle")==0 && f.runs("far")== (patched ? 1:0),"tool/catalyst isolation");
        f.receive("slow",1); f.through(120,400,4);
        f.completed();
        require(f.refunds.get("cat")==1 && f.refunds.get("die")==1,"lost reusable token");
        checks++;
    }

    private void queueHoles() {
        var p=plan(List.of(b("gate",1),b("read",1),b("later",1),b("busy",1),b("another",1),b("last",1),b("join",1)),
                List.of(gate("gate","slow","left","die",0),gate("read","raw2","p2","die",0),
                        r("later","p3",1,"raw3",1),r("busy","p4",1,"raw4",1),
                        gate("another","raw5","p5","die",0),r("last","p6",1,"raw6",1),
                        r("join","target",1,"left",1,"p2",1,"p3",1,"p4",1,"p5",1,"p6",1)));
        Fixture f=new Fixture(p,Map.of("slow",1L));
        f.busyUntil.put("busy",204L);
        f.through(0,144,8);
        for(String id:List.of("read","later","another","last"))
            require(f.runs(id)==(patched?1:0),"multi-window "+id);
        require(f.runs("busy")==0,"preflight");
        f.receive("slow",1); f.through(144,400,8); f.completed(); checks++;
    }

    private void ordinary() {
        var f0=solder(145872);
        Fixture f=new Fixture(f0.job.plan(),Map.of("slow",1L),GraphJobRuntime.Backend.GRAPH);
        f.receive("slow",1); f.through(0,300,4); f.completed();
        require(f.job.backend()==GraphJobRuntime.Backend.GRAPH,"legacy backend");
        Fixture zero=solder(145872);
        zero.through(0,200,0);
        require(zero.pushes.isEmpty() && zero.preflights.isEmpty(),"zero budget");
        checks+=2;
    }

    private void itemHint() {
        var f=solder(145872);
        ItemEvidence evidence=(ItemEvidence)(Object)f.job;
        require(evidence.aewindow$missing("left"),"false negative");
        require(!evidence.aewindow$missing("right") && !evidence.aewindow$missing("absent"),"global false positive");
        f.receive("slow",1);
        require(!evidence.aewindow$missing("left"),"stale hint");
        checks++;
    }

    private void timing() {
        Durations.reset();
        var timing = new JitPoolTiming<String>();
        Map<String,Long> pool = Map.of("longOut",1L);
        for (int t=0;t<42;t++) {
            timing.tick(t,true);
            if (t%21==0) timing.confirmed(pool,pool);
            if (t%21==20) timing.drained("longOut");
        }
        require(Durations.score("longOut")==20,"duration sample");
        var p=plan(List.of(b("gate",1),b("short",1),b("long",1),b("join",1)),
                List.of(gate("gate","slow","left","die",0),r("short","shortOut",1,"x",1),
                        r("long","longOut",1,"y",1),r("join","target",1,"left",1,"longOut",1,"shortOut",1)));
        Fixture f=new Fixture(p,Map.of("slow",1L));
        f.through(0,100,1);
        require(f.first("long")>=0 && f.first("long")<f.first("short"),"duration ranking "+f.pushes);
        f.receive("slow",1); f.through(100,220,1); f.completed();
        Durations.reset(); checks++;
    }

    private void guard() {
        TickBudget.reset();
        long t=100_000_000;
        TickBudget.start(t);
        var guard=TickBudget.current(1);
        var s=Settings.current;
        require(guard.remaining(t,s)==s.serverNanos(),"server budget");
        guard.charge(1000);
        require(TickBudget.current(1).remaining(t,s)==s.serverNanos()-1000,"shared budget");
        require(guard.remaining(t+48_000_000,s)==0,"late tick");
        TickBudget.end(t+55_000_000); TickBudget.start(t+70_000_000);
        require(guard.remaining(t+70_000_000,s)==s.serverNanos()/8,"slow server throttle");
        TickBudget.reset(); checks++;
    }

    private void offByConfig() {
        var old=Settings.current;
        Settings.current=new Settings(false,0,0,0,0,false,false,false);
        try {
            Fixture f=solder(145872);
            f.through(0,120,4);
            require(f.runs("motor")==0,"config bypass");
            f.receive("slow",1); f.through(120,300,4); f.completed();
        } finally { Settings.current=old; }
        checks++;
    }
}
