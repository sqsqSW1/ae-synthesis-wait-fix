package org.cgse.core;

import static org.cgse.core.Fixture.*;
import dev.aewindow.*;
import java.util.*;

/** Controlled schedules use virtual ticks, never wall-clock as a speedup claim. */
final class Stress {
    private final boolean patched;
    Stress(boolean patched) { this.patched=patched; }

    void run() {
        for(int quota : new int[]{1024,4096}) {
            long[] elapsed = new long[9];
            long[] start = new long[elapsed.length];
            for(int i=0;i<elapsed.length;i++) {
                Fixture f = twoBranches(quota);
                elapsed[i]=f.tick;
                start[i]=f.first("longB");
            }
            Arrays.sort(start);
            Arrays.sort(elapsed);
            System.out.println("benchmark quota="+quota+" runs="+elapsed.length+" B_first_median="+start[4]+
                    " end_median="+elapsed[4]+" end_min="+elapsed[0]+" end_max="+elapsed[8]+" (virtual ticks)");
        }
        deep();
        randomOrders(Integer.getInteger("aewindow.cases",250));
    }

    private Fixture twoBranches(int quota) {
        var p = plan(List.of(b("longA",1),b("barrier",1),b("longB",1),b("join",1)),
                List.of(r("longA","slow",1,"ore",1),gate("barrier","slow","left","tool",1872),
                        r("longB","right",1,"solder",144000),r("join","target",1,"left",1,"right",1)));
        var f = new Fixture(p,Map.of());
        f.delay.put("longA",400L);
        f.delay.put("longB",300L);
        f.through(0,1200,quota);
        f.completed();
        require(f.first("longA")==0 && (patched ? f.first("longB")<400 : f.first("longB")==400),"parallel branch");
        require(patched ? f.tick<700 : f.tick==700, "virtual completion "+f.tick);
        return f;
    }

    private void deep() {
        // One far-away leaf, hundreds of intervening virtual-token barriers.
        var steps = new ArrayList<PlanStep>();
        var recipes = new ArrayList<GraphRecipe<String>>();
        var args = new ArrayList<Object>();
        for(int i=0;i<472;i++) {
            String id="blocked"+i, out="p"+i;
            steps.add(b(id,1)); recipes.add(gate(id,"slow",out,"die",1));
            args.add(out); args.add(1);
        }
        steps.add(b("far",42)); recipes.add(r("far","dust",2,"rod",1));
        args.add("dust"); args.add(84);
        steps.add(b("join",1)); recipes.add(r("join","target",1,args.toArray()));
        var f = new Fixture(plan(steps,recipes),Map.of("slow",472L));
        f.through(0,400,1024);
        long early=f.runs("far");
        require(early==(patched?42:0),"deep lookahead "+early);
        f.receive("slow",472);
        f.through(400,1600,1024); f.completed();
        System.out.println("deep gates=472 early_runs="+early+" total_runs="+f.runs("far")+" delivered=1");
    }

    private void randomOrders(int count) {
        Random random = new Random(0x1455_0AEL);
        long accepted=0, early=0, loads=0, rejected=0;
        for(int trial=0;trial<count;trial++) {
            try {
                var steps = new ArrayList<PlanStep>();
                var recipes = new ArrayList<GraphRecipe<String>>();
                var args = new ArrayList<Object>();
                steps.add(b("first",1));
                recipes.add(gate("first","slow","p0","tool",1872));
                args.add("p0"); args.add(1);
                int width=6+random.nextInt(25);
                long solder=1872;
                int[] limits=new int[width], reject=new int[width], lag=new int[width], busy=new int[width];
                for(int i=1;i<width;i++) {
                    int n=1+random.nextInt(8);
                    int cost=1+random.nextInt(12000);
                    String id="r"+i, out="p"+i;
                    if(i%3==0) recipes.add(gate(id,"wire"+i,out,"tool",cost));
                    else recipes.add(r(id,out,1,"solder",cost,"wire"+i,1));
                    solder+=(long)n*cost;
                    steps.add(b(id,n)); args.add(out); args.add(n);
                    limits[i]=1+random.nextInt(4);
                    reject[i]=random.nextInt(3);
                    busy[i]=4*random.nextInt(28);
                    lag[i]=4*random.nextInt(12);
                }
                steps.add(b("join",1)); recipes.add(r("join","target",1,args.toArray()));
                long extra=random.nextLong(solder);
                var f = new Fixture(plan(steps,recipes),extra==0?Map.of("slow",1L):Map.of("slow",1L,"solder",extra));
                for(int i=1;i<width;i++) {
                    f.cap.put("r"+i,(long)limits[i]);
                    f.refusals.put("r"+i,reject[i]);
                    f.delay.put("r"+i,(long)lag[i]);
                    f.busyUntil.put("r"+i,(long)busy[i]);
                }
                int quota=1+random.nextInt(8);
                long release=160+4*random.nextInt(60);
                for(long t=0;t<6000&&!f.job.finished();t+=4) {
                    if(t==80 && extra>0) f.receive("solder",extra);
                    if(t==release) {
                        require(f.job.held("solder")>=1872,"front consumed by shortcut");
                        early+=f.pushes.size();
                        f.receive("slow",1);
                    }
                    if(t==48 || t==196 || t==412) {f.reload();loads++;}
                    if(t==120) f.job.suspend(true);
                    if(t==140) f.job.suspend(false);
                    f.step(t,quota);
                }
                f.completed();
                accepted+=f.pushes.size();
                rejected+=f.rejectedTotal;
            } catch(Throwable e) { throw new AssertionError("random trial "+trial,e); }
        }
        if(count>0) require(patched ? early>0 : early==0,"unexpected early pushes="+early);
        System.out.println("PASS random="+count+" seed=0x14550ae accepted="+accepted+" early="+early+
                " refused="+rejected+" reloads="+loads+" ledger_mismatches=0");
    }
}
