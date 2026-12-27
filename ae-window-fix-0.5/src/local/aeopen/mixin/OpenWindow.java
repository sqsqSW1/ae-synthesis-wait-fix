package local.aeopen.mixin;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.function.ToLongFunction;
import org.cgse.core.PlanStep;
import local.aeopen.Gate;
import java.util.ArrayDeque;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets="org.cgse.core.JitGraphScheduler",remap=false)
abstract class OpenWindow {
    @Unique private Gate.Memo aew$memo;
    @Unique private boolean aew$changed;
    @Inject(method="resourceChanged(Ljava/lang/Object;)V",at=@At("HEAD"))
    private void aew$resource(Object key, CallbackInfo ci){
        aew$changed=true;
    }
    @Unique private long aew$next;
    @Unique private long aew$deepAt;
    @Inject(method="poll(JLjava/util/function/ToLongFunction;Ljava/util/function/ToLongFunction;)Lorg/cgse/core/PlanStep$Batch;",at=@At("HEAD"))
    private void aew$poll(long tick, ToLongFunction<?> available, ToLongFunction<?> forecast,
                          CallbackInfoReturnable<PlanStep.Batch> info) {
        if(tick<aew$next || available==null)return;
        boolean deep=tick>=aew$deepAt;
        // No changes since last probe: leave CGSE polling alone until fallback.
        if(!deep && !aew$changed)return;
        if(aew$memo==null)aew$memo=new Gate.Memo();
        if(Gate.tryOpen(this,available,tick,deep,aew$memo)){
            aew$changed=false;
            if(deep)aew$deepAt=tick+40;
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
    }
    @Inject(method="accepted(J)V",at=@At("RETURN"))
    private void aew$after(long runs, CallbackInfo ci){
        if(ready!=aew$previous && !aew$previous.isEmpty())ready.addAll(aew$previous);
        aew$previous=null;
        aew$changed=true;
    }
}
