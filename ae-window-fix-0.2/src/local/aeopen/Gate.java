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
    // Shared plain inputs are allowed only after reserving every unfinished run.
    // Outputs, catalysts and configuration keys remain exclusive in both directions.
    private static final class Claims {
        final Set<Object> exclusive=new HashSet<>();
        final Map<Object,Long> required=new HashMap<>();
        void add(GraphRecipe<Object> r,long runs){
            exclusive.addAll(r.outputs().keySet());
            exclusive.addAll(r.executionOutputs().keySet());
            for(var slot:r.slots()){
                if(slot.configuration()||slot.reusable())exclusive.add(slot.key());
                else {
                    long amount=slot.amount(),prev=required.getOrDefault(slot.key(),0L);
                    if(amount<=0 || runs>(Long.MAX_VALUE-prev)/amount)exclusive.add(slot.key());
                    else required.put(slot.key(),prev+amount*runs);
                }
            }
        }
        boolean permits(GraphRecipe<Object> r,long runs,ToLongFunction<Object> owned){
            for(Object key:r.outputs().keySet())if(exclusive.contains(key)||required.containsKey(key))return false;
            for(Object key:r.executionOutputs().keySet())if(exclusive.contains(key)||required.containsKey(key))return false;
            for(var slot:r.slots()){
                if(exclusive.contains(slot.key()))return false;
                if((slot.configuration()||slot.reusable())&&required.containsKey(slot.key()))return false;
            }
            for(var e:r.dispatchInputs(runs).entrySet()){
                long have=owned.applyAsLong(e.getKey()),need=e.getValue();
                if(need<0||have<need||have-need<required.getOrDefault(e.getKey(),0L))return false;
            }
            return true;
        }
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
            Claims claims=new Claims();
            int count=0;
            // Include earlier batches even when waiting for a different ingredient.
            for(int i=head;i<start;i++){
                var b=leaves.get(i);
                if(b.runs()==0)continue;
                if(groups.containsKey(i))return true;
                if(ordered.containsKey(i) && !(get(ordered.get(i),"original") instanceof PlanStep.Batch))return true;
                claims.add(recipes.get(b.recipe()),b.runs());
            }

            for(int i:q){
                if(i!=start+count || count>=16 || groups.containsKey(i))break;
                var b=leaves.get(i);
                if(b.runs()<=0)break;
                var r=recipes.get(b.recipe());
                if(ordered.containsKey(i) && (!(get(ordered.get(i),"original") instanceof PlanStep.Batch)
                        || r.configurationInputs().isEmpty()))break;
                if(!claims.permits(r,b.runs(),(ToLongFunction<Object>)available))break;
                claims.add(r,b.runs());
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