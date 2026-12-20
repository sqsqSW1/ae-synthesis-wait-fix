package validation;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import java.lang.reflect.Proxy;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.cgse.core.*;
import org.gtlcore.gtlcore.integration.ae2.crafting.CraftingDispatchReason;
import org.gtlcore.gtlcore.integration.ae2.graph.GraphCpuController;
import org.gtlcore.gtlcore.integration.ae2.graph.GraphCpuHost;

/** Real AEKey API and GTL controller, synthetic keys and an active host. No world or registry. */
public final class HintProbe {
    private static final class Key extends AEKey {
        public AEKeyType getType() { throw new UnsupportedOperationException(); }
        public AEKey dropSecondary() { return this; }
        public Object getPrimaryKey() { return this; }
        public ResourceLocation getId() { throw new UnsupportedOperationException(); }
        public CompoundTag toTag() { throw new UnsupportedOperationException(); }
        public void writeToPacket(FriendlyByteBuf buf) { throw new UnsupportedOperationException(); }
        public void addDrops(long n, List<ItemStack> drops, Level l, BlockPos p) { throw new UnsupportedOperationException(); }
        protected Component computeDisplayName() { throw new UnsupportedOperationException(); }
    }

    public static void run(boolean enabled) throws Exception {
        AEKey slow=new Key(), raw=new Key(), die=new Key(), left=new Key(), right=new Key(), target=new Key();
        Map<String,GraphRecipe<AEKey>> recipes = new LinkedHashMap<>();
        recipes.put("gate",new GraphRecipe<>("gate","gate",List.of(
            new GraphRecipe.Slot<>(slow,1L,0),new GraphRecipe.Slot<>(raw,1L,1),new GraphRecipe.Slot<>(die,1L,2,true,true)),
            Map.of(left,1L,die,1L)));
        recipes.put("side",new GraphRecipe<>("side","side",List.of(new GraphRecipe.Slot<>(raw,1L,0)),Map.of(right,1L)));
        recipes.put("end",new GraphRecipe<>("end","end",List.of(new GraphRecipe.Slot<>(left,1L,0),new GraphRecipe.Slot<>(right,1L,1)),Map.of(target,1L)));
        var steps=new PlanStep.Sequence(List.of(new PlanStep.Batch("gate",1),new PlanStep.Batch("side",1),new PlanStep.Batch("end",1)));
        var plan=new GraphPlan<>(target,1,false,steps,recipes,Map.of(slow,1L,die,1L,raw,2L),Map.of(),Map.of(),GraphPlan.Result.FEASIBLE,0,0);
        var job=new GraphJobRuntime<>(plan,Map.of(raw,1L,die,1L),Map.of(slow,1L,raw,1L),Map.of(),GraphJobRuntime.Backend.JIT_GRAPH);
        var adapter=new GraphJobRuntime.Adapter<AEKey>() {
            public long capacity(GraphRecipe<AEKey> r,long n){throw new AssertionError("unexpected preflight");}
            public GraphJobRuntime.Outcome push(GraphRecipe<AEKey> r,long n,Map<AEKey,Long> inputs){throw new AssertionError();}
            public long deliver(AEKey k,long n){return n;}
            public long refund(AEKey k,long n){return n;}
        };
        job.tick(adapter,0,1024);
        if(!"WAIT_INPUT".equals(job.reason())) throw new AssertionError("setup "+job.reason());
        var host=(GraphCpuHost)Proxy.newProxyInstance(HintProbe.class.getClassLoader(),new Class[]{GraphCpuHost.class},
                (proxy,m,a)->{if(m.getName().equals("active")) return true; throw new UnsupportedOperationException(m.getName());});
        var controller=new GraphCpuController(host);
        var field=GraphCpuController.class.getDeclaredField("runtime");
        field.setAccessible(true);
        field.set(controller,job);
        int shortMask=controller.reasonMask(left), stockedMask=controller.reasonMask(right), externalMask=controller.reasonMask(slow);
        int inputs=CraftingDispatchReason.WAITING_FOR_INPUTS.mask();
        if(shortMask!=inputs || stockedMask!=(enabled?0:inputs) ||
                externalMask!=CraftingDispatchReason.WAITING_FOR_EXTERNAL.mask()) throw new AssertionError("masks "+shortMask+" "+stockedMask+" "+externalMask);
        job.suspend(true);
        if(controller.reasonMask(right)!=CraftingDispatchReason.JOB_SUSPENDED.mask()) throw new AssertionError("suspension hidden");
        System.out.println("[WindowProbe] PASS hints missing="+shortMask+" stocked="+stockedMask+" external="+externalMask+" suspended=preserved");
    }
}
