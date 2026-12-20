package local.aediag;

import java.lang.reflect.Field;
import java.util.*;
import org.cgse.core.PlanStep;

/** Optional bounded, read-only snapshot. No access setter or queue operations. */
final class Queues {
    String summary="未观察到 JIT 轮询";
    final Map<String,String> locations=new HashMap<>();
    final Set<String> later=new LinkedHashSet<>();
    private static Object read(Object o,String name) throws ReflectiveOperationException {
        Field f=o.getClass().getDeclaredField(name);
        if(!f.trySetAccessible())throw new IllegalAccessException(name);
        return f.get(o);
    }
    private int seen;
    private void mark(List<?> leaves,Map<?,?> ordered,Collection<?> q,String pos, boolean deferred) {
        for(Object i:q) {
            if(++seen>4096)return;
            if(!(i instanceof Integer n) || n<0 || n>=leaves.size())continue;
            if(!(leaves.get(n) instanceof PlanStep.Batch b) || b.runs()<=0)continue;
            String label=pos+"#"+n+(ordered.containsKey(n)?"(有序)":"");
            String prior=locations.putIfAbsent(b.recipe(),label);
            if(prior!=null)locations.put(b.recipe(),prior.endsWith("+")?prior:prior+"+");
            else if(deferred)later.add(b.recipe());
        }
    }
    Queues(Object s) {
        if(s==null)return;
        try {
            List<?> leaves=(List<?>)read(s,"leaves");
            Map<?,?> ordered=(Map<?,?>)read(s,"ordered");
            Collection<?> ready=(Collection<?>)read(s,"ready"), windows=(Collection<?>)read(s,"windows");
            Map<?,?> waiting=(Map<?,?>)read(s,"waiting");
            mark(leaves,ordered,ready,"就绪",false);
            for(Object q:waiting.values()) {
                if(seen>=4096)break;
                mark(leaves,ordered,(Collection<?>)q,"等待",false);
            }
            int i=0;
            for(Object w:windows) {
                if(seen>=4096 || i>=256)break;
                mark(leaves,ordered,(Collection<?>)read(w,"queue"),"后续区间"+(++i),true);
            }
            summary="队首索引="+read(s,"head")+" 就绪节点="+ready.size()+" 等待键="+waiting.size()
                +" 后续区间="+windows.size()+" 有序节点="+ordered.size()+
                (seen>=4096 || i<windows.size()?" (位置采样截断)":"");
        } catch(ReflectiveOperationException | RuntimeException | LinkageError e) {
            summary="区间字段不可读："+e.getClass().getSimpleName();
            locations.clear();later.clear();
        }
    }
}
