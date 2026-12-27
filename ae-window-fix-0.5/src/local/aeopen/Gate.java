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
    // The sole owner of a memo is its scheduler. No live balances are cached.
    public static final class Memo {
        private int[] ranks;
        private int emptyScans;
        public int delay(){return emptyScans>=2?40:10;}
        private final Claims claims=new Claims();
        private void prioritize(List<Integer> promoted,List<PlanStep.Batch> leaves,
                                Map<String,GraphRecipe<Object>> recipes){
            if(promoted.size()<2 || leaves.size()>2048)return;
            if(ranks==null){
                int[] scores=new int[leaves.size()];
                var downstream=new HashMap<Object,Integer>();
                // Approximate the longest downstream path using visible batch outputs.
                // Only use this hint within an already funded set.
                for(int i=leaves.size()-1;i>=0;i--){
                    var b=leaves.get(i);
                    if(b.runs()==0)continue;
                    var r=recipes.get(b.recipe());
                    int score=1;
                    for(var k:r.executionOutputs().keySet())
                        if(!r.inputs().containsKey(k))score=Math.max(score,1+downstream.getOrDefault(k,0));
                    scores[i]=score;
                    for(var slot:r.slots())if(!slot.configuration()&&!slot.reusable())
                        downstream.merge(slot.key(),score,Math::max);
                }
                ranks=scores;
            }
            promoted.sort((x,y)->Integer.compare(ranks[y],ranks[x]));
        }
    }
    private static final class Claims {
        // Compile immutable recipe metadata once. The generation counter resets
        // all reservation state lazily, never the inventory (read live below).
        private final Map<Object,Key> keys=new HashMap<>();
        private final IdentityHashMap<GraphRecipe<Object>,Profile> profiles=new IdentityHashMap<>();
        private long epoch=1;
        final class Key {
            final Object id;
            long stamp,reserve;
            boolean produced,config,exclusive;
            Key(Object id){this.id=id;}
            Key current(){
                if(stamp!=epoch){
                    stamp=epoch;
                    reserve=0;
                    produced=config=exclusive=false;
                }
                return this;
            }
        }
        Key key(Object id){return keys.computeIfAbsent(id,Key::new);}
        // 0 ordinary input, 1 reusable configuration, 2 physical config/tool
        record Input(Key k,long amount,int kind){}
        final class Profile {
            final Key[] outputs;
            final Input[] inputs;
            final boolean splittable;
            Profile(GraphRecipe<Object> r){
                var physical=new ArrayList<Key>();
                int j=0;
                for(var k:r.outputs().keySet())if(!virtual(r,k))physical.add(key(k));
                outputs=physical.toArray(Key[]::new);
                inputs=new Input[r.inputs().size()];
                boolean simple=true;
                for(var e:r.inputs().entrySet()){
                    Object k=e.getKey();
                    int kind=virtual(r,k)?1:
                            (r.configurationInputs().containsKey(k)||r.reusableInputs().containsKey(k)?2:0);
                    if(kind==2 || (kind==0 && r.outputs().containsKey(k)))simple=false;
                    inputs[j++]=new Input(key(k),e.getValue(),kind);
                }
                splittable=simple;
            }
        }
        Profile profile(GraphRecipe<Object> r){
            var p=profiles.get(r);
            if(p==null){p=new Profile(r);profiles.put(r,p);}
            return p;
        }
        void clear(){
            epoch++;
            budget=512;protectedRegions=partial=sharedConfig=0;
        }
        int partial,sharedConfig;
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
                    var p=profile(r);
                    for(var k:p.outputs)k.current().exclusive=true;
                    for(var in:p.inputs)in.k.current().exclusive=true;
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
        // Only pure, reusable configuration keys absent from BOTH physical
        // input and physical output qualify. Equality uses the complete AE key.
        static boolean virtual(GraphRecipe<Object> r,Object k){
            var qty=r.inputs().get(k);
            return qty!=null && qty.equals(r.reusableInputs().get(k))
                    && qty.equals(r.configurationInputs().get(k))
                    && !r.executionOutputs().containsKey(k)
                    && qty.equals(r.outputs().get(k));
        }
        void add(GraphRecipe<Object> r,long runs){
            Profile p=profile(r);
            for(Key k:p.outputs)k.current().produced=true;
            for(Input in:p.inputs){
                Key k=in.k.current();
                if(in.kind==1){
                    // Profile.outputs excludes only proven synthetic returns.
                    k.config=true;
                }else if(in.kind==2)k.exclusive=true;
                else if(in.amount<=0 || runs>(Long.MAX_VALUE-k.reserve)/in.amount)k.exclusive=true;
                else k.reserve+=in.amount*runs;
            }
        }
        boolean permits(GraphRecipe<Object> r,long runs,ToLongFunction<Object> owned){
            Profile p=profile(r);
            boolean split=false,reused=false;
            for(Key k:p.outputs){
                k.current();
                if(k.exclusive||k.reserve!=0||k.produced||k.config)return false;
            }
            for(Input in:p.inputs){
                Key k=in.k.current();
                if(k.exclusive||in.amount<=0)return false;
                if(in.kind==1){
                    if(k.reserve!=0||k.produced||owned.applyAsLong(k.id)<in.amount)return false;
                    reused|=k.config;
                    continue;
                }
                if(k.config)return false;
                if(in.kind==2){
                    if(k.reserve!=0||k.produced)return false;
                    var needed=r.dispatchInputs(runs).get(k.id);
                    if(needed!=null && owned.applyAsLong(k.id)<needed)return false;
                    continue;
                }
                long have=owned.applyAsLong(k.id);
                if(have<k.reserve)return false;
                long funded=(have-k.reserve)/in.amount;
                if(funded<1)return false;
                if(funded<runs){
                    if(k.reserve!=0 || !p.splittable)return false;
                    split=true;
                }
            }
            if(split)partial++;
            if(reused)sharedConfig++;
            return true;
        }
    }
    @SuppressWarnings("unchecked")
    public static boolean tryOpen(Object s,ToLongFunction<?> available,long tick,boolean deep,Memo memo){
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
            Claims claims=memo.claims;
            claims.clear();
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
                memo.emptyScans++;
                if(idleNotices<20 && tick%200<10){
                    idleNotices++;
                    System.out.println("[AEWindowFix] v0.5.0 tick="+tick+" head="+head
                            +" partial="+claims.partial+" sharedConfig="+claims.sharedConfig+" deep="+deep+" protected="+claims.protectedRegions+" windows="+depth+" skipped="+skipped+" promoted=[]");
                }
                return true;
            }
            memo.emptyScans=0;
            memo.prioritize(promoted,leaves,recipes);
            for(int j=0;j<replacements.size();j++)windows.removeFirst();
            for(int j=replacements.size()-1;j>=0;j--){
                Object w=replacements.get(j);
                if(w!=null)windows.addFirst(w);
            }
            ready.addAll(promoted);
            if(notices<40){
                notices++;
                System.out.println("[AEWindowFix] v0.5.0 tick="+tick+" head="+head
                    +" partial="+claims.partial+" sharedConfig="+claims.sharedConfig+" deep="+deep+" protected="+claims.protectedRegions+" windows="+depth+" skipped="+skipped+" promoted="+promoted.size());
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
