package local.aeopen.mixin;
import java.util.Map;
import local.aeopen.Latency;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets="org.cgse.core.JitPoolTiming",remap=false)
abstract class PoolListener implements Latency.Source {
    public Latency aew$tracker(){return aew$latency;}
    @Unique private Latency aew$latency;

    @Inject(method="tick(JZ)V",at=@At("HEAD"))
    private void aew$tick(long tick,boolean enabled,CallbackInfo ci){
        if(aew$latency==null)aew$latency=new Latency();
        aew$latency.tick(tick);
    }
    @Inject(method="confirmed(Ljava/util/Map;Ljava/util/Map;)V",at=@At("HEAD"))
    private void aew$sent(Map<?,?> out,Map<?,?> pending,CallbackInfo ci){
        if(aew$latency!=null)aew$latency.confirmed(out,pending);
    }
    @Inject(method="drained(Ljava/lang/Object;)V",at=@At("HEAD"))
    private void aew$back(Object key,CallbackInfo ci){
        if(aew$latency!=null)aew$latency.drained(key);
    }
}
