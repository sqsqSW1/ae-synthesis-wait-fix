package verify;
import java.nio.file.*;
import java.util.*;
import local.aediag.Sink;
import org.cgse.core.*;

public class Scenario implements GraphJobRuntime.Adapter<String>{
 final StringBuilder events=new StringBuilder();
 int checks,attempts;
 public long capacity(GraphRecipe<String> r,long n){checks++;return checks==1?0:n;}
 public GraphJobRuntime.Outcome push(GraphRecipe<String> r,long runs,Map<String,Long> in){
  events.append(r.id()).append(" ").append(runs).append(" ").append(in.get("rod")).append('\n');
  return ++attempts==1?GraphJobRuntime.Outcome.REJECTED:GraphJobRuntime.Outcome.ACCEPTED;
 }
 public long deliver(String key,long n){events.append("delivery ").append(n).append('\n');return n;}
 public long refund(String key,long n){events.append("refund ").append(n).append('\n');return n;}
 public static void main(String[] args)throws Exception{
  Path dir=Path.of("build/verify-"+args[0]);
  Sink.start(dir);
  var all=new StringBuilder();
  for(var backend:GraphJobRuntime.Backend.values()){
   var a=new Scenario();
   var r=new GraphRecipe<String>("powder","sample",List.of(new GraphRecipe.Slot<>("rod",1)),Map.of("minecraft:blaze_powder",2L));
   var plan=new GraphPlan<String>("minecraft:blaze_powder",84L,false,new PlanStep.Batch(r.id(),42L),
    Map.of(r.id(),r),Map.of("rod",42L),Map.of(),Map.of(),GraphPlan.Result.FEASIBLE,1L,0L);
   var rt=new GraphJobRuntime<String>(plan,Map.of(),Map.of("rod",42L),Map.of(),backend);
   for(int i=0;i<=200&&!rt.finished();i+=4){
    if(i==40 && rt.accept("rod",42L,false)!=42L)throw new AssertionError();
    rt.tick(a,i,1);
    if(rt.receivable("minecraft:blaze_powder")>0L)rt.accept("minecraft:blaze_powder",84L,false);
   }
   String result=backend+" "+rt.state()+" dispatches="+rt.dispatches()+" holds="+rt.held("rod")+" attempts="+a.attempts+" preflight="+a.checks;
   System.out.println(result);
   if(!rt.finished()||rt.held("rod")!=0 || a.attempts!=2 || rt.dispatches()!=1 || !a.events.toString().contains("delivery 84"))throw new AssertionError(result);
   all.append(result).append('\n').append(a.events);
  }
  for(boolean cfg:List.of(false,true))all.append(new Branches(args[0].equals("observed")).run(cfg)).append('\n');
  Files.writeString(Path.of("build/"+args[0]+".txt"),all);
  Thread.sleep(350);
  String log=Files.readString(dir.resolve("latest.log"));
  if(args[0].equals("observed") && (!log.contains("缺输入")||!log.contains("选中")||
       !log.contains("minecraft:blaze_powder@powder 剩余=42 位置=后续区间")||
       !log.contains("推送结果")||log.contains("异常")||log.contains("不可读")))throw new AssertionError(log.substring(0,Math.min(log.length(),500)));
 }
}
