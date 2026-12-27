package local.aeopen.mixin;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.function.ToLongFunction;
import org.cgse.core.PlanStep;
import local.aeopen.Gate;
import local.aeopen.Latency;
import java.util.ArrayDeque;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets="org.cgse.core.JitGraphScheduler",remap=false)
abstract class OpenWindow {
    @Shadow private PlanStep.Batch offered;
    @Unique private Latency.Source aew$source;
    @Unique private Gate.Memo aew$memo;
    @Unique private boolean aew$changed;
    @Inject(method="resourceChanged(Ljava/lang/Object;)V",at=@At("HEAD"))
    private void aew$resource(Object key, CallbackInfo ci){
        if(aew$memo!=null && aew$memo.change(key,head)){
            aew$next=Math.min(aew$next,lastPoll+4);
            aew$deepAt=Math.min(aew$deepAt,lastPoll+4);
        }
        aew$changed=true;
    }
    @Shadow @Final private java.util.Map<?,?> waiting;
    @Shadow private int head;
    @Shadow private long lastPoll;
    @Inject(method="finished()Z",at=@At("RETURN"))
    private void aew$finish(CallbackInfoReturnable<Boolean> info){
        if(aew$memo!=null && info.getReturnValueZ())aew$memo.finish(lastPoll);
    }
    @Unique private long aew$next;
    @Unique private long aew$deepAt;
    @Inject(method="poll(JLjava/util/function/ToLongFunction;Ljava/util/function/ToLongFunction;)Lorg/cgse/core/PlanStep$Batch;",at=@At("HEAD"))
    private void aew$poll(long tick, ToLongFunction<?> available, ToLongFunction<?> forecast,
                          CallbackInfoReturnable<PlanStep.Batch> info) {
        if(available==null || !ready.isEmpty() || waiting.isEmpty())return;
        if(tick<aew$next && (aew$memo==null || !aew$memo.due(tick)))return;
        boolean deep=tick>=aew$deepAt || (aew$memo!=null && aew$memo.due(tick));
        // No changes since last probe: leave CGSE polling alone until fallback.
        if(!deep && !aew$changed && (aew$memo==null || !aew$memo.continuing()))return;
        if(aew$memo==null)aew$memo=new Gate.Memo();
        if(Gate.tryOpen(this,available,tick,deep,aew$memo)){
            aew$changed=false;
            if(deep)aew$deepAt=tick+aew$memo.interval();
            aew$next=tick+aew$memo.delay();
        }
    }
    // accepted() assigns ready = windows.removeFirst().queue when head advances.
    // A promoted batch may still be queued (including after partial acceptance).
    @Shadow private ArrayDeque<Integer> ready;
    @Unique private ArrayDeque<Integer> aew$previous;
    @Inject(method="accepted(J)V",at=@At("HEAD"))
    private void aew$before(long runs, CallbackInfo ci){
        aew$previous=ready;
        if(aew$source==null)aew$source=Gate.source(this);
        if(aew$source!=null && offered!=null && aew$source.aew$tracker()!=null)
            aew$source.aew$tracker().accepted(offered.recipe(),runs,lastPoll);
        if(aew$memo!=null)aew$memo.progress(lastPoll);
    }
    @Inject(method="accepted(J)V",at=@At("RETURN"))
    private void aew$after(long runs, CallbackInfo ci){
        if(ready!=aew$previous && !aew$previous.isEmpty())ready.addAll(aew$previous);
        aew$previous=null;
        aew$changed=true;
    }
}
