package local.aeopen;

import java.util.*;

/** One tracker per JIT timing pool. History is a bounded hint, never funding. */
public final class Latency {
    private static final ThreadLocal<Map<Object,Integer>> history=ThreadLocal.withInitial(
        ()->new LinkedHashMap<Object,Integer>(128,0.75f,true){
            protected boolean removeEldestEntry(Map.Entry<Object,Integer> e){return size()>1024;}
        });
    private final Map<Object,Long> pending=new HashMap<>();
    private long tick;
    public void tick(long t){
        if(t<tick)pending.clear();
        tick=t;
    }
    public void confirmed(Map<?,?> outputs,Map<?,?> outstanding){
        if(outputs.size()!=1){
            for(var k:outputs.keySet())if(outstanding.containsKey(k) && (pending.size()<1024 || pending.containsKey(k)))pending.put(k,-1L);
            return;
        }
        var key=outputs.keySet().iterator().next();
        if(!outstanding.containsKey(key))return;
        if(pending.size()>=1024 && !pending.containsKey(key))return;
        if(pending.putIfAbsent(key,tick)!=null)pending.put(key,-1L);
    }
    public void drained(Object key){
        Long start=pending.remove(key);
        if(start==null||start<0||tick<=start||tick-start>2400)return;
        int elapsed=(int)(tick-start);
        Map<Object,Integer> h=history.get();
        if(elapsed<8&&!h.containsKey(key))return;
        h.merge(key,elapsed,(old,v)->(old*3+v+2)/4);
    }
    public static int estimate(Object key){return history.get().getOrDefault(key,0);}
}
