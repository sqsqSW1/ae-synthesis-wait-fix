package local.aediag;

import org.cgse.core.*;
import java.util.*;
import java.lang.reflect.Method;
import static local.aediag.Trace.*;

final class Report {
    private static final ClassValue<Optional<Method>> GET_ID=new ClassValue<>() {
        protected Optional<Method> computeValue(Class<?> type) {
            try { return Optional.of(type.getMethod("getId")); }
            catch(ReflectiveOperationException | RuntimeException | LinkageError ex){return Optional.empty();}
        }
    };
    static String key(Object k) {
        if(k==null)return "?";
        if(k instanceof String s)return s;
        try {
            Method m=GET_ID.get(k.getClass()).orElse(null);
            if(m!=null) {
                String id=String.valueOf(m.invoke(k));
                return id+(k.getClass().getSimpleName().contains("Fluid")?"[mB]":"");
            }
        } catch(ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
        return k.getClass().getSimpleName();
    }
    private static String shortId(String id) {return id==null?"?":id.substring(0,Math.min(id.length(),10));}
    private static String recipe(GraphRecipe<?> r) {
        if(r==null)return "?";
        StringJoiner out=new StringJoiner("+");
        for(Object k:r.outputs().keySet()) {
            out.add(key(k));if(out.length()>100)break;
        }
        return out+"@"+shortId(r.id());
    }
    static <K> String render(GraphJobRuntime<K> rt, Job j) {
        StringBuilder b=new StringBuilder(1800);
        b.append("作业 J").append(j.id).append(" 目标=").append(key(rt.plan().target())).append(" ×").append(rt.plan().amount())
         .append(" 引擎=").append(rt.backend()).append(" tick=").append(j.tick).append(" 状态=").append(rt.state())
         .append(" 整单原因=").append(empty(rt.reason())).append(" 暂停=").append(rt.suspended())
         .append(" 版本及发配均无变化tick=").append(j.tick-j.lastProgress).append('\n');
        b.append("  本轮额度=").append(j.budget).append(" 本轮成功=").append(j.thisSent)
         .append(" | 统计轮数=").append(j.rounds).append(" 检查=").append(j.checks).append(" JIT轮询=").append(j.polls)
         .append(" 选中=").append(j.picks).append(" 受阻=").append(j.blocked).append(" 批量限制=").append(j.limits)
         .append(" 预检=").append(j.offers).append(" 预检零容量=").append(j.zero).append(" 推送=").append(j.pushes)
         .append(" 接受=").append(j.accepted).append(" 接受加工次数=").append(j.runs)
         .append(" 引擎成功发配=").append(j.sent).append(" 观测累计=").append(j.totalAccepted)
         .append(" 平均/峰值μs=").append(j.nanos/j.rounds/1000).append('/').append(j.peak/1000).append('\n');
        Queues queues=new Queues(j.scheduler==null?null:j.scheduler.get());
        b.append("  ").append(queues.summary).append('\n');
        var recipes=rt.plan().recipes();
        Set<String> interesting=new LinkedHashSet<>();
        LinkedHashMap<String,Integer> lines=new LinkedHashMap<>();
        Set<String> seenPick=new HashSet<>();
        for(int i=0;i<j.used;i++) {
            Event e=j.events[i];
            if(e.kind==PICK&&!seenPick.add(e.id))continue;
            if(e.kind==MISSING||e.kind==FULL||e.kind==LIMITED||e.kind==OFFER&&e.actual==0||e.kind==PUSH&&e.actual==0)
                interesting.add(e.id);
            String label=recipe(recipes.get(e.id));
            String text=switch(e.kind) {
                case PICK -> "选中 "+label+" 计划次数="+e.requested;
                case MISSING -> "缺输入 "+label+" 缺少="+key(e.key);
                case FULL -> "输出容量不足 "+label+" 输出="+key(e.key);
                case LIMITED -> "JIT限制 "+label+" "+e.requested+"→"+e.actual;
                case OFFER -> "供应预检 "+label+" 请求="+e.requested+" 可接="+e.actual+" 反馈="+empty(e.reason);
                case PUSH -> "推送结果 "+label+" 加工次数="+e.requested+" "+e.key+" 反馈="+empty(e.reason);
                default -> "?";
            };
            lines.merge("    t="+e.tick+" "+text,1,Integer::sum);
        }
        int displayed=0;
        for(var line:lines.entrySet()) {
            String text=line.getKey();
            if(displayed>=40 && !(text.contains("缺输入")||text.contains("可接=0")||text.contains("REJECTED")
                ||text.contains("IN_DOUBT")||text.contains("JIT限制")))continue;
            if(displayed>=60)break;
            b.append(line.getKey());if(line.getValue()>1)b.append(" ×").append(line.getValue());
            b.append('\n'); displayed++;
        }
        if(j.clipped>0 || displayed<lines.size())b.append("  事件采样截断=").append(j.clipped)
                .append(" 合并后省略行数=").append(lines.size()-displayed).append('\n');
        var expected=rt.expected();
        b.append("  待回/待补项目=").append(expected.size()).append(" ");
        int count=0;
        for(var entry:expected.entrySet()){
            if(++count>12){b.append("…");break;}
            b.append(key(entry.getKey())).append('=').append(entry.getValue()).append(' ');
        }
        b.append('\n');
        var pending=rt.pendingRuns();
        List<String> full=new ArrayList<>(), missing=new ArrayList<>(), deferred=new ArrayList<>();
        int scanned=0, enough=0,later=0;
        for(var entry:pending.entrySet()) {
            if(scanned>=4096)break;
            var r=recipes.get(entry.getKey()); if(r==null||entry.getValue()<=0)continue;
            scanned++;
            boolean fits=true;
            for(var pair:r.inputs().entrySet())if(rt.held(pair.getKey())<pair.getValue()){fits=false;break;}
            if(fits){
                enough++;
                if(queues.later.contains(r.id())) {
                    later++;if(deferred.size()<6)deferred.add(r.id());
                }
            }
            if(interesting.contains(r.id()))continue;
            if((fits && full.size()>=24) || (!fits && missing.size()>=8))continue;
            (fits?full:missing).add(r.id());
        }
        b.append("  剩余配方种类=").append(pending.size()).append(" 检查=").append(scanned)
         .append(" 单次够料=").append(enough).append(" 其中定位于后续区间=").append(later)
         .append("（逐项独立核算，未扣共享预留）\n");
        // Always include the original reproduction case if still pending.
        LinkedHashSet<String> list=new LinkedHashSet<>();
        int search=0;
        for(String id:pending.keySet()){
            if(++search>4096)break;
            var r=recipes.get(id); if(r==null)continue;
            for(K k:r.outputs().keySet())if(key(k).equals("minecraft:blaze_powder")){list.add(id);break;}
        }
        interesting.stream().limit(8).forEach(list::add);
        list.addAll(deferred);
        list.addAll(full); list.addAll(missing);
        count=0;
        for(String id:list) {
            if(id==null||!pending.containsKey(id))continue;
            var r=recipes.get(id); if(r==null)continue;
            if(++count>32)break;
            StringJoiner inputs=new StringJoiner(", ");
            boolean fits=true;
            for(var e:r.inputs().entrySet()) {
                long have=rt.held(e.getKey()), need=e.getValue();
                if(have<need)fits=false;
                if(inputs.length()<500)inputs.add(key(e.getKey())+"="+have+"/"+need+
                     (have<need?" 缺"+(need-have):"")+(r.configurationInputs().containsKey(e.getKey())?"[配置]":""));
            }
            b.append("    ").append(fits?"够一轮 ":"有缺口 ").append(recipe(r)).append(" 剩余=").append(pending.get(id))
             .append(" 位置=").append(queues.locations.getOrDefault(id,"未定位"))
             .append(" 持有/单次需求 ").append(inputs).append(inputs.length()>=500?" …":"").append('\n');
        }
        return b.append('\n').toString();
    }
    static String empty(String s) {return s==null||s.isEmpty()?"-":s;}
}
