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
    public static Latency.Source source(Object scheduler){
        try{
            return get(scheduler,"timing") instanceof Latency.Source source?source:null;
        }catch(ReflectiveOperationException ignored){return null;}
    }
    private static volatile boolean disabled;
    private static final int MAX_WINDOWS=96, MAX_DISTANCE=512, MAX_CHECKS=320, MAX_PROMOTIONS=32;
    // Shared plain inputs are allowed only after reserving every unfinished run.
    // The sole owner of a memo is its scheduler. No live balances are cached.
    public static final class Memo {
        private final Claims claims=new Claims();
        private final int[] ranks=new int[MAX_PROMOTIONS];
        private int emptyScans, resume, probes, yields, promotedCount, historyHits,partial,configs;
        private long start=-1, nanos, peak, reportAt;
        private boolean urgent,reported;
        private int wakes, rescans, rescued, reordered, changedFirst;
        private long lastProgress=-1,nextRescue=Long.MAX_VALUE,maxIdle;
        private final int[] baseline=new int[MAX_PROMOTIONS];
        public void progress(long tick){
            lastProgress=tick;
            nextRescue=Long.MAX_VALUE;
        }
        public boolean due(long tick){return tick>=nextRescue;}
        public int delay(){return urgent?4:emptyScans>=2?48:10;}
        public int interval(){return emptyScans>=2?120:40;}
        public boolean continuing(){return urgent;}
        public boolean change(Object key,int head){
            var k=claims.keys.get(key);
            if(k!=null)k.version++;
            // A nearby return is already handled by CGSE's own waking queue.
            Integer far=claims.watch.remove(key);
            if(far==null || far-head<=16)return false;
            wakes++;
            return true;
        }
        private void record(long tick,long elapsed){
            probes++;nanos+=elapsed;peak=Math.max(peak,elapsed);
            // One cumulative snapshot after startup and then at most every 600 ticks.
            if(tick>=reportAt && probes>=2){
                reportAt=tick+600;
                report(tick,"sample");
            }
        }
        private void report(long tick,String phase){
            System.out.println("[AEWindowFix] v0.7.0 "+phase+" tick="+tick+" scans="+probes
                +" wakes="+wakes+" yielded="+yields+" promoted="+promotedCount+" partial="+partial
                +" sharedConfig="+configs+" history="+historyHits+" cachedMiss="+claims.hits
                +" rescueScans="+rescans+" rescued="+rescued+" maxIdleTicks="+maxIdle
                +" reserveBlocked="+claims.reserved+" outputBlocked="+claims.outputBlocked
                +" orderedBlocked="+claims.orderedBlocked+" regionBlocked="+claims.regions
                +" suppliedDeficit="+claims.supplied+" lastBlockTick="+claims.lastTick+" lastIndex="+claims.lastIndex
                +" held="+claims.lastHave+" reserved="+claims.lastReserve+" unit="+claims.lastUnit
                +" malformed="+claims.malformed+" historyReordered="+reordered+" historyFirst="+changedFirst
                +" scanUs="+nanos/1000+" maxScanUs="+peak/1000);
        }
        public void finish(long tick){
            if(!reported && probes>0){reported=true;report(tick,"end");}
        }
        // Bound lookahead to the vicinity of the candidates, not the whole plan.
        // Only order fully validated promotions; ties keep the original order.
        private void prioritize(List<Integer> promoted,List<PlanStep.Batch> leaves,
                                Map<String,GraphRecipe<Object>> recipes){
            if(promoted.size()<2)return;
            boolean warm=Latency.warm();
            int last=promoted.size()-1;
            int end=Math.min(leaves.size()-1,promoted.get(last)+(probes<2?12:32));
            int spent=0;
            for(int i=end;last>=0;i--){
                if(spent>=128 && i>promoted.get(last))i=promoted.get(last);
                var batch=leaves.get(i);
                if(batch.runs()==0)continue;
                var r=recipes.get(batch.recipe());
                var p=claims.profiles.get(r);
                if(p==null && i!=promoted.get(last) && spent>=48)continue;
                if(p==null)p=claims.profile(r);
                spent++;
                int score=8,plain=8;
                for(var k:p.outputs){
                    k.current();
                    int wait=warm?Latency.estimate(k.id,r.id(),batch.runs()):0;
                    if(wait>0)historyHits++;
                    int weight=8+Math.min(18,k.users*3);
                    plain=Math.max(plain,weight+k.plain);
                    int value=weight+Math.min(160,wait/4)+k.path;
                    score=Math.max(score,value);
                }
                for(var in:p.inputs)if(in.kind==0){
                    var k=in.k.current();
                    k.users++;
                    k.path=Math.max(k.path,score);
                    k.plain=Math.max(k.plain,plain);
                }
                if(i==promoted.get(last)){baseline[last]=plain;ranks[last--]=score;}
            }
            int best=0;
            for(int i=1;i<promoted.size();i++)if(baseline[i]>baseline[best])best=i;
            int oldFirst=promoted.get(best);
            boolean different=false;
            for(int i=1;i<promoted.size();i++){
                int j=i,v=ranks[i],base=baseline[i];
                var candidate=promoted.get(i);
                while(j>0 && ranks[j-1]<v){
                    baseline[j]=baseline[j-1];ranks[j]=ranks[j-1];
                    promoted.set(j,promoted.get(j-1));j--;
                }
                baseline[j]=base;ranks[j]=v;
                promoted.set(j,candidate);
            }
            if(!warm)return;
            if(promoted.get(0)!=oldFirst)changedFirst++;
            for(int i=1;i<promoted.size();i++){
                if(baseline[i]>baseline[i-1] || (baseline[i]==baseline[i-1] && promoted.get(i)<promoted.get(i-1))){
                    different=true;break;
                }
            }
            if(different)reordered++;
        }
    }
    private static final class Claims {
        // Compile immutable recipe metadata once. The generation counter resets
        // all reservation state lazily, never the inventory (read live below).
        private final Map<Object,Key> keys=new HashMap<>();
        private final IdentityHashMap<GraphRecipe<Object>,Profile> profiles=new IdentityHashMap<>();
        private long epoch=1;
        private final Map<Object,Integer> watch=new HashMap<>();
        private void watch(Object key,int index){
            Integer old=watch.get(key);
            if(old==null?watch.size()<1024:old<index)watch.put(key,index);
        }
        final class Key {
            final Object id;
            long stamp,reserve,version;
            int path,plain,users;
            boolean produced,config,exclusive;
            Key(Object id){this.id=id;}
            Key current(){
                if(stamp!=epoch){
                    stamp=epoch;path=plain=users=0;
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
            Key missing;
            long missingVersion;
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
        // Defer costly profile construction and prefix materialization until a
        // candidate can actually start. A negative hint can only skip a probe.
        boolean absent(GraphRecipe<Object> r,ToLongFunction<Object> owned,int index){
            var cached=profiles.get(r);
            if(cached!=null){
                if(!refresh && cached.missing!=null && cached.missing.version==cached.missingVersion){
                    hits++;return true;
                }
                return false;
            }
            var slots=r.slots();
            for(int j=0;j<slots.size();j++){
                var slot=slots.get(j);
                if(!slot.configuration()&&!slot.reusable() && owned.applyAsLong(slot.key())<slot.amount()){
                    watch(slot.key(),index);
                    return true;
                }
            }
            return false;
        }
        void clear(){
            epoch++;blocked=false;
            budget=512;protectedRegions=partial=sharedConfig=0;
        }
        boolean refresh=true,rescue,blocked;
        int reserved,outputBlocked,orderedBlocked,regions,malformed,supplied,lastIndex=-1;
        long now,lastTick=-1,lastHave,lastReserve,lastUnit;
        private boolean shortage(Input input,long have){
            reserved++;
            Key k=input.k;
            watch(k.id,index);
            if(rescue && have>=input.amount && lastTick!=now){
                lastTick=now;lastIndex=index;
                lastHave=have;lastReserve=k.reserve;lastUnit=input.amount;
            }
            return false;
        }
        int hits,index;
        int partial,sharedConfig;
        int budget=512, protectedRegions;
        // Visit each repeat body once, irrespective of the number of turns.
        // Incomplete coverage is a hard stop. Never enqueue a compound node.
        // While stalled, count gross input of every original turn. Never
        // credit future production, nor share outputs or physical tools.
        boolean protect(PlanStep root,Map<String,GraphRecipe<Object>> recipes,Object group)
                throws ReflectiveOperationException {
            if(rescue && (group==null || get(group,"unpaid")==null)){
                long turns=group==null?1:(long)get(group,"periods");
                if(turns>0)return reserveBody(root,recipes,turns,0);
            }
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
        boolean reserveBody(PlanStep step,Map<String,GraphRecipe<Object>> recipes,long n,int depth){
            if(--budget<0 || depth>32)return false;
            if(step instanceof PlanStep.Batch b){
                var r=recipes.get(b.recipe());
                if(r==null || b.runs()<=0 || b.runs()>Long.MAX_VALUE/n)return false;
                add(r,b.runs()*n);
                for(Key k:profile(r).outputs)k.current().exclusive=true;
                return true;
            }
            if(step instanceof PlanStep.Repeat repeat){
                long times=repeat.times();
                return times>0 && times<=Long.MAX_VALUE/n && reserveBody(repeat.body(),recipes,n*times,depth+1);
            }
            if(step instanceof PlanStep.Sequence seq){
                for(var child:seq.children())if(!reserveBody(child,recipes,n,depth+1))return false;
                return true;
            }
            return false;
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
            // Cache only an absolute shortage of one unit of work, never a
            // positive balance or a decision involving another batch's reservation.
            if(!refresh && p.missing!=null && p.missing.version==p.missingVersion){
                hits++;return false;
            }
            p.missing=null;
            boolean split=false,reused=false,supplying=false;
            for(Key k:p.outputs){
                k.current();
                // Supplying an earlier deficit cannot consume that reservation.
                // Limit this exception to a single, strictly physical output.
                if(k.exclusive||k.produced||k.config){outputBlocked++;return false;}
                if(k.reserve!=0){
                    blocked=true;
                    if(!rescue || !p.splittable || p.outputs.length!=1 ||
                            !r.executionOutputs().containsKey(k.id) || owned.applyAsLong(k.id)>=k.reserve){
                        outputBlocked++;return false;
                    }
                    supplying=true;
                }
            }
            for(Input in:p.inputs){
                Key k=in.k.current();
                if(k.exclusive||in.amount<=0){blocked=true;regions++;return false;}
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
                if(have<in.amount){
                    p.missing=k;p.missingVersion=k.version;
                    return false;
                }
                if(have<k.reserve)return shortage(in,have);
                long funded=(have-k.reserve)/in.amount;
                if(funded<1)return shortage(in,have);
                if(funded<runs){
                    if(k.reserve!=0 || !p.splittable)return shortage(in,have);
                    split=true;
                }
            }
            if(supplying)supplied++;
            if(split)partial++;
            if(reused)sharedConfig++;
            return true;
        }
    }
    @SuppressWarnings("unchecked")
    public static boolean tryOpen(Object s,ToLongFunction<?> available,long tick,boolean deep,Memo memo){
        if(disabled)return false;
        long begin=System.nanoTime();
        boolean measuring=false;
        try{
            if(get(s,"offered")!=null || ((Map<?,?>)get(s,"waiting")).isEmpty())return false;
            var ready=(ArrayDeque<Integer>)get(s,"ready");
            var windows=(ArrayDeque<Object>)get(s,"windows");
            if(!ready.isEmpty() || windows.isEmpty() || !((Deque<?>)get(s,"waking")).isEmpty())return false;
            measuring=true;
            if(memo.start<0){memo.start=tick;memo.reportAt=tick+200;memo.lastProgress=tick;}
            long idle=tick-memo.lastProgress;
            memo.maxIdle=Math.max(memo.maxIdle,idle);
            boolean rescue=(idle>=32 && deep) || (memo.claims.rescue && memo.continuing());
            if(rescue){memo.rescans++;memo.nextRescue=Long.MAX_VALUE;}
            boolean cold=tick-memo.start<40;
            int maxPromoted=memo.probes==0?14:cold && !Latency.warm()?16:MAX_PROMOTIONS;
            int newProfiles=memo.probes==0?32:160;
            int floor=memo.resume+16;
            boolean extending=memo.resume>0;
            deep|=extending;
            memo.urgent=false;
            memo.resume=0;
            var ordered=(Map<Integer,Object>)get(s,"ordered");
            var groups=(Map<Integer,Object>)get(s,"groups");
            var leaves=(List<PlanStep.Batch>)get(s,"leaves");
            // Keep a small dependency graph in one ranking pass even on a cold JVM.
            if(leaves.size()<=32)floor=Math.max(floor,32);
            var recipes=(Map<String,GraphRecipe<Object>>)get(s,"recipes");
            // Amortize tail discovery on long jobs without widening every probe.
            int windowLimit=rescue?448:deep?224:MAX_WINDOWS;
            int distanceLimit=rescue?1536:deep?1024:MAX_DISTANCE;
            int checkLimit=rescue?1024:deep?768:MAX_CHECKS;
            int head=(int)get(s,"head");
            int cursor=head, last=head, scanned=0, depth=0;
            Claims claims=memo.claims;
            claims.clear();
            claims.now=tick;
            claims.rescue=rescue;
            claims.refresh=rescue || deep && !extending;
            int oldSize=claims.profiles.size();
            var promoted=new ArrayList<Integer>(maxPromoted);
            var replacements=new ArrayList<Object>();
            // Window queues can have holes from prior promotions and CGSE seeding.
            // Walk the plan itself so pending retries and in-flight partial batches
            // outside the window queues still get their full reservation.
            for(Object window:windows){
                if(depth>=windowLimit)break;
                depth++;
                var q=(ArrayDeque<Integer>)get(window,"queue");
                if(q.isEmpty() || (int)get(window,"start")!=q.getFirst()){claims.malformed++;return true;}
                int before=promoted.size();
                for(int i:q){
                    if(i<=last){claims.malformed++;return true;}
                    if(i-head>distanceLimit || scanned>=checkLimit){claims.blocked=true;break;}
                    // Pause at a complete candidate boundary. On continuation
                    // re-validate the prefix; never retain a live queue or claims.
                    if((memo.probes==0 && scanned>=64) || claims.profiles.size()-oldSize>=newProfiles ||
                            (scanned>=floor && (scanned&15)==0 && System.nanoTime()-begin>=650_000)){
                        memo.resume=scanned;
                        memo.urgent=true;
                        memo.yields++;
                        break;
                    }
                    var b=leaves.get(i);
                    if(b.runs()<=0){claims.malformed++;return true;}
                    var r=recipes.get(b.recipe());
                    if(claims.absent(r,(ToLongFunction<Object>)available,i)){
                        // cursor stays behind: every skipped node will be
                        // reserved before the next viable promotion.
                        last=i;
                        scanned++;
                        continue;
                    }
                    while(cursor<i){
                        if(claims.profiles.size()-oldSize>=newProfiles){
                            memo.resume=Math.max(1,scanned);
                            memo.urgent=true;
                            memo.yields++;
                            break;
                        }
                        var prior=leaves.get(cursor);
                        if(prior.runs()>0){
                            var region=compound(cursor,groups,ordered);
                            if(region!=null){
                                if(!claims.protect(region,recipes,groups.get(cursor)))break;
                            }else claims.add(recipes.get(prior.recipe()),prior.runs());
                        }
                        cursor++;
                    }
                    if(cursor!=i){claims.blocked=true;break;}
                    var region=compound(i,groups,ordered);
                    if(region!=null){
                        if(!claims.protect(region,recipes,groups.get(i)))break;
                        scanned++;
                        last=i;
                        cursor++;
                        continue;
                    }
                    last=i;
                    scanned++;
                    claims.index=i;
                    if(ordered.containsKey(i)&&r.configurationInputs().isEmpty())claims.orderedBlocked++;
                    else if(claims.permits(r,b.runs(),(ToLongFunction<Object>)available)){
                        promoted.add(i);
                    }else {
                        var miss=claims.profile(r).missing;
                        if(miss!=null)claims.watch(miss.id,i);
                    }
                    claims.add(r,b.runs());
                    cursor++;
                    if(promoted.size()>=maxPromoted)break;
                }
                // Build all replacements before touching the live scheduler.
                if(before==promoted.size())replacements.add(window);
                else {
                    var rest=new ArrayDeque<>(q);
                    // The prefix is still ascending until prioritize() runs.
                    if(promoted.size()-before==q.size())rest.clear();
                    else if(q.size()<=32 || promoted.get(promoted.size()-1).equals(q.getLast())){
                        rest.removeIf(idx->Collections.binarySearch(promoted,idx)>=0);
                    }else{
                        // Dense leading run, common during large fan-outs.
                        int j=before;
                        while(j<promoted.size() && promoted.get(j).equals(rest.getFirst())){
                            rest.removeFirst();j++;
                        }
                        if(j<promoted.size())rest.removeIf(idx->Collections.binarySearch(promoted,idx)>=0);
                    }
                    Object replacement=null;
                    if(!rest.isEmpty()){
                        var ctor=window.getClass().getDeclaredConstructor(int.class,ArrayDeque.class);
                        ctor.setAccessible(true);
                        replacement=ctor.newInstance(rest.getFirst(),rest);
                    }
                    replacements.add(replacement);
                }
                if(last<q.getLast() || promoted.size()>=maxPromoted || scanned>=checkLimit)break;
            }
            if(promoted.isEmpty()){
                if(!memo.urgent){
                    memo.emptyScans++;
                    // An exhausted continuation has already covered the cold
                    // prefix twice. Distant resource events still wake it at +4.
                    if(extending && !claims.blocked)memo.emptyScans=Math.max(2,memo.emptyScans);
                }
                if(!rescue && (claims.blocked || depth>=windowLimit || scanned>=checkLimit))
                    memo.nextRescue=Math.max(tick+4,memo.lastProgress+32);
                return true;
            }
            if(rescue)memo.rescued+=promoted.size();
            memo.emptyScans=0;
            memo.prioritize(promoted,leaves,recipes);
            for(int j=0;j<replacements.size();j++)windows.removeFirst();
            for(int j=replacements.size()-1;j>=0;j--){
                Object w=replacements.get(j);
                if(w!=null)windows.addFirst(w);
            }
            ready.addAll(promoted);
            memo.promotedCount+=promoted.size();
            memo.partial+=claims.partial;
            memo.configs+=claims.sharedConfig;
            if(promoted.size()==maxPromoted)memo.urgent=true;
            return true;
        } catch(ReflectiveOperationException|RuntimeException ex){
            disabled=true;
            System.err.println("[AEWindowFix] disabled: "+ex);
            return true;
        } finally {
            if(measuring)memo.record(tick,System.nanoTime()-begin);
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
