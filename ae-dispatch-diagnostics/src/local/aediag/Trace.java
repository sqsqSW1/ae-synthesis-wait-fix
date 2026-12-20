package local.aediag;

import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.cgse.core.*;

/** No calls to providers, inventories or the scheduler. Hot callbacks only retain facts. */
public final class Trace {
    private Trace() {}
    private static final AtomicInteger IDS = new AtomicInteger();
    private static final ThreadLocal<Local> LOCAL=ThreadLocal.withInitial(Local::new);
    private static final class Local {
        final WeakHashMap<GraphJobRuntime<?>,Job> jobs=new WeakHashMap<>();
        Job active;
        int nesting;
    }
    static final int PICK=1, MISSING=2, FULL=3, LIMITED=4, OFFER=5, PUSH=6;
    static final class Event {
        int kind;
        String id, reason;
        Object key;
        long requested, actual, tick;
        void clear(){id=reason=null; key=null;}
    }
    static final class Job {
        final int id=IDS.incrementAndGet();
        final Event[] events=new Event[256];
        long tick, lastReport, start, nanos, peak, beforeChecks, checks, totalAccepted, rounds;
        long budget, sent, polls, picks, blocked, limits, offers, zero, pushes, accepted, runs, clipped;
        long lastProgress, lastVersion;
        int used, thisSent;
        String current;
        java.lang.ref.WeakReference<Object> scheduler;
        boolean firstSample=true;
        Job(long tick) {
            lastProgress=lastReport=tick;
            for(int i=0;i<events.length;i++)events[i]=new Event();
        }
        void add(int kind,String id,Object key,long requested,long actual,String reason) {
            // Reserve space for blocked inputs and failed attempts in busy intervals.
            boolean important=kind==MISSING || kind==FULL || kind==LIMITED || (kind==OFFER&&actual==0) ||
                              (kind==PUSH&&actual==0);
            if(used>=(important?events.length:192)) {clipped++; return;}
            Event e=events[used++];
            e.tick=tick; e.kind=kind; e.id=id; e.key=key; e.requested=requested; e.actual=actual; e.reason=reason;
        }
        void reset() {
            for(int i=0;i<used;i++)events[i].clear();
            used=0; nanos=peak=checks=sent=polls=picks=blocked=limits=offers=zero=pushes=accepted=runs=clipped=rounds=0;
            firstSample=false; lastReport=tick;
        }
    }
    private static Job active() {
        if(!Sink.enabled)return null;
        Local l=LOCAL.get();
        return l.nesting==1 ? l.active : null;
    }
    public static void enter(GraphJobRuntime<?> runtime,long tick,int budget) {
        if(!Sink.enabled)return;
        try {
            Local l=LOCAL.get();
            if(l.nesting>0 && l.active!=null && l.active.tick!=tick){l.active=null;l.nesting=0;}
            if(++l.nesting!=1)return;
            Job j=l.jobs.computeIfAbsent(runtime,k->new Job(tick));
            l.active=j;
            j.tick=tick; j.budget=budget; j.current=null; j.beforeChecks=runtime.checks();
            j.start=System.nanoTime();
        } catch(RuntimeException | LinkageError e) {error(e);}
    }
    public static void pick(Object scheduler,PlanStep.Batch batch) {
        Job j=active(); if(j==null)return;
        if(j.scheduler==null || j.scheduler.get()!=scheduler)
            j.scheduler=new java.lang.ref.WeakReference<>(scheduler);
        j.polls++;
        j.current=batch==null?null:batch.recipe();
        if(batch!=null) { j.picks++;j.add(PICK,j.current,null,batch.runs(),0,null); }
    }
    public static void blocked(Object key,boolean capacity) {
        Job j=active(); if(j==null)return;
        j.blocked++;j.add(capacity?FULL:MISSING,j.current,key,0,0,null);
    }
    public static void limit(long requested,long result) {
        Job j=active();if(j==null || requested==result)return;
        j.limits++;j.add(LIMITED,j.current,null,requested,result,null);
    }
    public static void offer(GraphRecipe<?> r,long requested,long capacity,String why) {
        Job j=active();if(j==null || r==null)return;
        j.offers++; if(capacity==0)j.zero++;
        j.add(OFFER,r.id(),null,requested,capacity,why);
    }
    public static void push(GraphRecipe<?> r,long runs,GraphJobRuntime.Outcome result,String why) {
        Job j=active();if(j==null || r==null)return;
        boolean ok=result==GraphJobRuntime.Outcome.ACCEPTED;
        j.pushes++;if(ok){j.accepted++;j.runs+=runs;}
        j.add(PUSH,r.id(),result,runs,ok?1:0,why);
    }
    public static void leave(GraphJobRuntime<?> runtime,int count) {
        if(!Sink.enabled)return;
        try {
            Local l=LOCAL.get();
            if(l.nesting==0 || --l.nesting!=0)return;
            Job j=l.active;l.active=null;
            if(j==null)return;
            long ns=System.nanoTime()-j.start;
            j.nanos+=ns; j.peak=Math.max(ns,j.peak);j.rounds++;
            j.checks+=runtime.checks()-j.beforeChecks;
            j.thisSent=count;j.sent+=count;j.totalAccepted+=count;
            boolean changed=j.firstSample || count>0 || runtime.version()!=j.lastVersion;
            if(changed)j.lastProgress=j.tick;
            j.lastVersion=runtime.version();
            if(j.firstSample || j.tick-j.lastReport>=20 || runtime.finished()) {
                try { Sink.send(Report.render(runtime,j)); }
                finally {j.reset();}
            }
        } catch(RuntimeException | LinkageError e) {error(e);}
    }
    private static void error(Throwable e) {
        try {
            LOCAL.remove();
            Sink.send("诊断异常，已丢弃本轮记录 "+e.getClass().getName()+"\n");
        } catch(RuntimeException | LinkageError ignored) {}
    }
}
