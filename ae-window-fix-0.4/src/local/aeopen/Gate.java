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
    private static int notices, idleNotices;
    private static final int MAX_WINDOWS=96, MAX_DISTANCE=512, MAX_CHECKS=320, MAX_PROMOTIONS=32;
    // Shared plain inputs are allowed only after reserving every unfinished run.
    // Outputs, catalysts and configuration keys remain exclusive in both directions.
    private static final class Claims {
        final Set<Object> exclusive=new HashSet<>();
        final Map<Object,Long> required=new HashMap<>();
        int budget=512, protectedRegions;
        // Visit each repeat body once, irrespective of the number of turns.
        // Incomplete coverage is a hard stop. Never enqueue a compound node.
        boolean protect(PlanStep root,Map<String,GraphRecipe<Object>> recipes){
            var todo=new ArrayDeque<PlanStep>();
            todo.push(root);
            while(!todo.isEmpty()){
                if(--budget<0)return false;
                var step=todo.pop();
                if(step instanceof PlanStep.Batch b){
                    var r=recipes.get(b.recipe());
                    if(r==null)return false;
                    exclusive.addAll(r.outputs().keySet());
                    exclusive.addAll(r.executionOutputs().keySet());
                    exclusive.addAll(r.inputs().keySet());
                    for(var slot:r.slots())exclusive.add(slot.key());
                }else if(step instanceof PlanStep.Repeat repeat){
                    todo.push(repeat.body());
                }else if(step instanceof PlanStep.Sequence seq){
                    if(seq.children().size()>budget-todo.size())return false;
                    todo.addAll(seq.children());
                }else return false;
            }
            protectedRegions++;
            return true;
        }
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
    public static boolean tryOpen(Object s,ToLongFunction<?> available,long tick,boolean deep){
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
            // Amortize tail discovery on long jobs without widening every probe.
            int windowLimit=deep?224:MAX_WINDOWS;
            int distanceLimit=deep?1024:MAX_DISTANCE;
            int checkLimit=deep?768:MAX_CHECKS;
            int head=(int)get(s,"head");
            int cursor=head, scanned=0, skipped=0, depth=0;
            Claims claims=new Claims();
            var promoted=new ArrayList<Integer>();
            var replacements=new ArrayList<Object>();
            // Window queues can have holes from prior promotions and CGSE seeding.
            // Walk the plan itself so pending retries and in-flight partial batches
            // outside the window queues still get their full reservation.
            for(Object window:windows){
                if(depth>=windowLimit)break;
                depth++;
                var q=(ArrayDeque<Integer>)get(window,"queue");
                if(q.isEmpty() || (int)get(window,"start")!=q.getFirst())return true;
                int before=promoted.size();
                for(int i:q){
                    if(i<=head || i<cursor)return true;
                    if(i-head>distanceLimit || scanned>=checkLimit)break;
                    while(cursor<i){
                        var prior=leaves.get(cursor);
                        if(prior.runs()>0){
                            var region=compound(cursor,groups,ordered);
                            if(region!=null){
                                if(!claims.protect(region,recipes))break;
                            }else claims.add(recipes.get(prior.recipe()),prior.runs());
                        }
                        cursor++;
                    }
                    if(cursor!=i)break;
                    var region=compound(i,groups,ordered);
                    if(region!=null){
                        if(!claims.protect(region,recipes))break;
                        scanned++;
                        skipped++;
                        cursor++;
                        continue;
                    }
                    var b=leaves.get(i);
                    if(b.runs()<=0)return true;
                    var r=recipes.get(b.recipe());
                    scanned++;
                    if((!ordered.containsKey(i)||!r.configurationInputs().isEmpty())
                            && claims.permits(r,b.runs(),(ToLongFunction<Object>)available)){
                        promoted.add(i);
                    }else skipped++;
                    claims.add(r,b.runs());
                    cursor++;
                    if(promoted.size()>=MAX_PROMOTIONS)break;
                }
                // Build all replacements before touching the live scheduler.
                if(before==promoted.size())replacements.add(window);
                else {
                    var rest=new ArrayDeque<>(q);
                    var selected=new HashSet<>(promoted.subList(before,promoted.size()));
                    rest.removeIf(selected::contains);
                    Object replacement=null;
                    if(!rest.isEmpty()){
                        var ctor=window.getClass().getDeclaredConstructor(int.class,ArrayDeque.class);
                        ctor.setAccessible(true);
                        replacement=ctor.newInstance(rest.getFirst(),rest);
                    }
                    replacements.add(replacement);
                }
                if(cursor<=q.getLast() || promoted.size()>=MAX_PROMOTIONS || scanned>=checkLimit)break;
            }
            if(promoted.isEmpty()){
                if(idleNotices<20 && tick%200<10){
                    idleNotices++;
                    System.out.println("[AEWindowFix] v0.4.0 tick="+tick+" head="+head
                            +" deep="+deep+" protected="+claims.protectedRegions+" windows="+depth+" skipped="+skipped+" promoted=[]");
                }
                return true;
            }
            for(int j=0;j<replacements.size();j++)windows.removeFirst();
            for(int j=replacements.size()-1;j>=0;j--){
                Object w=replacements.get(j);
                if(w!=null)windows.addFirst(w);
            }
            ready.addAll(promoted);
            if(notices<100){
                notices++;
                System.out.println("[AEWindowFix] v0.4.0 tick="+tick+" head="+head
                    +" deep="+deep+" protected="+claims.protectedRegions+" windows="+depth+" skipped="+skipped+" promoted="+promoted);
            }
            return true;
        } catch(ReflectiveOperationException|RuntimeException ex){
            disabled=true;
            System.err.println("[AEWindowFix] disabled: "+ex);
            return true;
        }
    }
    private static PlanStep compound(int i,Map<Integer,Object> groups,Map<Integer,Object> ordered)
            throws ReflectiveOperationException {
        if(groups.containsKey(i))return (PlanStep)Objects.requireNonNull(get(groups.get(i),"body"));
        if(!ordered.containsKey(i))return null;
        var original=(PlanStep)Objects.requireNonNull(get(ordered.get(i),"original"));
        return original instanceof PlanStep.Batch?null:original;
    }
}
