package local.aeopen;

import java.util.*;

/** Server-thread hints. No inventory decisions depend on these measurements. */
public final class Latency {
    public interface Source { Latency aew$tracker(); }
    private static final class History {
        String recipe;
        int average;
        final int[] bins=new int[16];
        void add(String id,long runs,int elapsed){
            average=blend(average,elapsed);
            if(id==null)return;
            if(!id.equals(recipe)){
                recipe=id;
                Arrays.fill(bins,0);
            }
            int b=bin(runs);
            bins[b]=blend(bins[b],elapsed);
        }
        static int blend(int old,int t){return old==0?t:(old*3+t+2)/4;}
        static int bin(long n){return Math.min(15,63-Long.numberOfLeadingZeros(Math.max(n,1L)));}
    }
    private static final ThreadLocal<Map<Object,History>> history=ThreadLocal.withInitial(
        ()->new LinkedHashMap<Object,History>(128,0.75f,true){
            protected boolean removeEldestEntry(Map.Entry<Object,History> e){return size()>1024;}
        });
    private record Sample(long start,String recipe,long runs){}
    private static final Sample INVALID=new Sample(-1,null,0);
    private final Map<Object,Sample> pending=new HashMap<>();
    private long tick,runs;
    private String recipe;
    public void tick(long t){
        if(t<tick)pending.clear();
        tick=t;
        recipe=null;
    }
    public void accepted(String id,long count,long now){
        recipe=now==tick && count>0?id:null;
        runs=count;
    }
    public void confirmed(Map<?,?> outputs,Map<?,?> outstanding){
        String id=recipe;
        recipe=null;
        if(outputs.size()!=1){
            for(var k:outputs.keySet())if(outstanding.containsKey(k) && (pending.size()<1024 || pending.containsKey(k)))pending.put(k,INVALID);
            return;
        }
        var key=outputs.keySet().iterator().next();
        if(!outstanding.containsKey(key))return;
        if(pending.size()>=1024 && !pending.containsKey(key))return;
        if(pending.containsKey(key) || !Objects.equals(outputs.get(key),outstanding.get(key))){
            pending.put(key,INVALID);
        }else pending.put(key,new Sample(tick,id,runs));
    }
    public void drained(Object key){
        Sample s=pending.remove(key);
        if(s==null||s.start<0||tick<=s.start||tick-s.start>2400)return;
        int elapsed=(int)(tick-s.start);
        var h=history.get();
        if(elapsed<8&&!h.containsKey(key))return;
        h.computeIfAbsent(key,k->new History()).add(s.recipe,s.runs,elapsed);
    }
    public static int estimate(Object key){
        var h=history.get().get(key);
        return h==null?0:h.average;
    }
    public static boolean warm(){return !history.get().isEmpty();}
    public static int estimate(Object key,String recipe,long runs){
        var h=history.get().get(key);
        if(h==null)return 0;
        if(h.recipe==null)return h.average/2;
        if(!h.recipe.equals(recipe))return 0;
        int b=History.bin(runs);
        if(h.bins[b]>0)return h.bins[b];
        for(int d=1;d<16;d++){
            if(b>=d && h.bins[b-d]>0)return h.bins[b-d];
            if(b+d<16 && h.bins[b+d]>0)return Math.max(1,h.bins[b+d]>>Math.min(3,d));
        }
        return 0;
    }
}
