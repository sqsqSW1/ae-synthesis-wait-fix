package local.aeopen;
import java.util.*;
import java.util.function.ToLongFunction;
import java.lang.reflect.*;
import org.cgse.core.*;

/** CGSE 0.5.0, on server thread only. Preserve contiguous head and one queue per index. */
public final class Gate {
    private static final ClassValue<Map<String,Field>> fields=new ClassValue<>(){
        protected Map<String,Field> computeValue(Class<?> type){
            Map<String,Field> m=new HashMap<>();
            for(Field f:type.getDeclaredFields()) if(f.trySetAccessible())m.put(f.getName(),f);
            return m;
        }
    };
    private static Object get(Object s,String key)throws ReflectiveOperationException {
        Field f=fields.get(s.getClass()).get(key);
        if(f==null)throw new NoSuchFieldException(key);
        return f.get(s);
    }
    private static volatile boolean disabled;
    private static int notices;
    private static Set<Object> keys(GraphRecipe<?> r){
        Set<Object> keys=new HashSet<>(r.executionOutputs().keySet());
        keys.addAll(r.outputs().keySet());
        for(var slot:r.slots())keys.add(slot.key());
        return keys;
    }
    @SuppressWarnings("unchecked")
    public static boolean tryOpen(Object s,ToLongFunction<?> available,long tick){
        if(disabled)return false;
        try{
            if(get(s,"offered")!=null || ((Map<?,?>)get(s,"waiting")).isEmpty())return false;
            var ready=(ArrayDeque<Integer>)get(s,"ready");
            var windows=(ArrayDeque<Object>)get(s,"windows");
            if(!ready.isEmpty() || windows.isEmpty() || !((Deque<?>)get(s,"waking")).isEmpty())return false;
            var ordered=(Map<Integer,Object>)get(s,"ordered");
            var groups=(Map<Integer,Object>)get(s,"groups");
            var leaves=(List<PlanStep.Batch>)get(s,"leaves");
            var recipes=(Map<String,GraphRecipe<Object>>)get(s,"recipes");
            Object next=windows.getFirst();
            int start=(int)get(next,"start"),head=(int)get(s,"head");
            if(start<=head || start-head>512)return true;
            var q=(ArrayDeque<Integer>)get(next,"queue");
            if(q.isEmpty() || q.getFirst()!=start)return true;
            Set<Object> busy=new HashSet<>();
            int count=0;
            // All unfinished steps in the current interval retain exclusive use of their keys.
            for(int i=head;i<start;i++){
                var b=leaves.get(i);
                if(b.runs()==0)continue;
                if(groups.containsKey(i))return true;
                if(ordered.containsKey(i) && !(get(ordered.get(i),"original") instanceof PlanStep.Batch))return true;
                busy.addAll(keys(recipes.get(b.recipe())));
            }
            Set<Object> used=new HashSet<>();
            for(int i:q){
                if(i!=start+count || count>=16 || groups.containsKey(i))break;
                var b=leaves.get(i);
                if(b.runs()<=0)break;
                var r=recipes.get(b.recipe());
                if(ordered.containsKey(i) && (!(get(ordered.get(i),"original") instanceof PlanStep.Batch)
                        || r.configurationInputs().isEmpty()))break;
                var keys=keys(r);
                if(!Collections.disjoint(keys,busy)||!Collections.disjoint(keys,used))break;
                if(r.dispatchInputs(b.runs()).entrySet().stream().anyMatch(e->
                    ((ToLongFunction<Object>)available).applyAsLong(e.getKey())<e.getValue()))break;
                used.addAll(keys);
                count++;
            }
            if(count==0)return true;
            // Build replacement before mutation. A partially consumed window must start at
            // the first untouched index or accepted() will never activate it.
            var rest=new ArrayDeque<>(q);
            var promoted=new ArrayList<Integer>();
            for(int j=0;j<count;j++)promoted.add(rest.removeFirst());
            Object replacement=null;
            if(!rest.isEmpty()){
                var ctor=next.getClass().getDeclaredConstructor(int.class,ArrayDeque.class);
                ctor.setAccessible(true);
                replacement=ctor.newInstance(rest.getFirst(),rest);
            }
            windows.removeFirst();
            if(replacement!=null)windows.addFirst(replacement);
            ready.addAll(promoted);
            if(notices++<60)System.out.println("[AEWindowFix] tick="+tick+" head="+head+" promoted="+promoted);
            return true;
        } catch(ReflectiveOperationException|RuntimeException ex){
            disabled=true;
            System.err.println("[AEWindowFix] disabled: "+ex);
            return true;
        }
    }
}