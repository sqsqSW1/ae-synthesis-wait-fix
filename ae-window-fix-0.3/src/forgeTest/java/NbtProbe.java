package validation;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import java.nio.file.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.cgse.core.*;
import org.gtlcore.gtlcore.integration.ae2.graph.GraphJobCodec;

/** Real GraphJobCodec + compressed NBT round trip. No player or world data. */
public final class NbtProbe implements GraphJobRuntime.Adapter<AEKey> {
    public static final AEKeyType TYPE = new AEKeyType(new ResourceLocation("awprobe:material"), Key.class, null) {
        public AEKey readFromPacket(FriendlyByteBuf b) { throw new UnsupportedOperationException(); }
        public AEKey loadKeyFromTag(CompoundTag tag) { return new Key(tag.m_128461_("material")); }
    };
    private static final class Key extends AEKey {
        private final String name;
        Key(String name) { this.name=name; }
        public AEKeyType getType() { return TYPE; }
        public AEKey dropSecondary() { return this; }
        public Object getPrimaryKey() { return name; }
        public ResourceLocation getId() { return new ResourceLocation("awprobe",name); }
        public CompoundTag toTag() {
            CompoundTag tag=new CompoundTag();
            tag.m_128359_("material",name);
            return tag;
        }
        public void writeToPacket(FriendlyByteBuf b) { throw new UnsupportedOperationException(); }
        public void addDrops(long n, List<ItemStack> drops, Level l, BlockPos p) { throw new UnsupportedOperationException(); }
        protected Component computeDisplayName() { throw new UnsupportedOperationException(); }
        @Override public boolean equals(Object o) { return o instanceof Key k && name.equals(k.name); }
        @Override public int hashCode() { return name.hashCode(); }
        @Override public String toString() { return name; }
    }
    private static final AEKey slow=new Key("slow"), die=new Key("die"), solder=new Key("solder"),
            left=new Key("left"), motor=new Key("motor"), target=new Key("target");
    private GraphJobRuntime<AEKey> job;
    private boolean hold;
    private long delivered, refunds, sent;
    private NbtProbe(GraphJobRuntime<AEKey> job, boolean hold) { this.job=job; this.hold=hold; }
    public long capacity(GraphRecipe<AEKey> r,long n) { return n; }
    public GraphJobRuntime.Outcome push(GraphRecipe<AEKey> r,long n,Map<AEKey,Long> inputs) {
        if (r.id().equals("motor")) sent+=n;
        if (!hold) r.executionOutputs().forEach((key,q)->receive(key,q*n));
        return GraphJobRuntime.Outcome.ACCEPTED;
    }
    private void receive(AEKey k,long n) { if (job.accept(k,n,false)!=n) throw new AssertionError("bad receipt "+k); }
    public long deliver(AEKey k,long n) {
        if (!target.equals(k)) throw new AssertionError("wrong target");
        delivered+=n; return n;
    }
    public long refund(AEKey k,long n) {
        if (!die.equals(k)) throw new AssertionError("unexpected refund "+k);
        refunds+=n; return n;
    }

    private static void save(Path file) throws Exception {
        var recipes=new LinkedHashMap<String,GraphRecipe<AEKey>>();
        recipes.put("gate",new GraphRecipe<>("gate","gate",List.of(new GraphRecipe.Slot<>(die,1L,0,true,true),
                new GraphRecipe.Slot<>(slow,1L,1),new GraphRecipe.Slot<>(solder,1872L,2)),Map.of(left,1L,die,1L)));
        recipes.put("motor",new GraphRecipe<>("motor","motor",List.of(new GraphRecipe.Slot<>(solder,48000L,0)),Map.of(motor,1L)));
        recipes.put("finish",new GraphRecipe<>("finish","finish",List.of(new GraphRecipe.Slot<>(left,1L,0),
                new GraphRecipe.Slot<>(motor,3L,1)),Map.of(target,1L)));
        var root=new PlanStep.Sequence(List.of(new PlanStep.Batch("gate",1),new PlanStep.Batch("motor",3),
                new PlanStep.Batch("finish",1)));
        var plan=new GraphPlan<>(target,1,false,root,recipes,Map.of(slow,1L,solder,145872L,die,1L),Map.of(),
                Map.of(),GraphPlan.Result.FEASIBLE,0,0);
        var job=new GraphJobRuntime<>(plan,Map.of(solder,145871L,die,1L),Map.of(slow,1L,solder,1L),
                Map.of(),GraphJobRuntime.Backend.JIT_GRAPH);
        var machine=new NbtProbe(job,true);
        for (long t=0;t<100;t+=4) job.tick(machine,t,1024);
        if (machine.sent!=2 || job.inFlight(motor)!=2 || job.held(solder)!=49871) throw new AssertionError("pre-save");
        var tag=GraphJobCodec.write(job.snapshot());
        NbtIo.m_128944_(tag,file.toFile());
        System.out.println("[WindowProbe] PASS GTL GraphJobCodec saved compressed NBT paid=2 inFlight=2 held=49871");
    }

    public static void run(String mode) throws Exception {
        Path file=Path.of(System.getProperty("probe.nbt"));
        if ("enabled".equals(mode)) save(file);
        if (!Files.exists(file)) return;
        var tag=NbtIo.m_128937_(file.toFile());
        var snapshot=GraphJobCodec.read(tag);
        var job=new GraphJobRuntime<>(snapshot);
        if (job.inFlight(motor)!=2 || job.held(solder)!=49871 || job.committedRuns().get("motor")!=2 ||
                job.externalWaiting(slow)!=1 || job.externalWaiting(solder)!=1) throw new AssertionError("bad reload");
        var machine=new NbtProbe(job,false);
        machine.receive(motor,2);
        machine.receive(solder,1);
        machine.receive(slow,1);
        for (long t=100;t<500 && !job.finished();t+=4) job.tick(machine,t,1024);
        if (job.state()!=GraphJobRuntime.State.COMPLETED || machine.sent!=1 || machine.delivered!=1 ||
                machine.refunds!=1 || job.committedRuns().get("motor")!=3 || !job.expected().isEmpty()
                || !job.owned().isEmpty()) throw new AssertionError("restored balance "+job.reason());
        System.out.println("[WindowProbe] PASS GTL GraphJobCodec restored mode="+mode+
                " newMotor=1 totalMotor=3 target=1 tokenRefund=1 outstanding=0");
    }
}
