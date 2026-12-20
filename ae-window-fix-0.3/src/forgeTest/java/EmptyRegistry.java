package probe;

import java.util.List;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Only for the pre-main probe. The AE2 registry does not exist before game initialization.
 * The constructor uses its size solely as the initial capacity of two tracking maps. */
@Mixin(targets="appeng.crafting.execution.ElapsedTimeTracker", remap=false)
abstract class EmptyRegistry {
    @Redirect(method="<init>()V",at=@At(value="INVOKE",target="Lappeng/api/stacks/AEKeyTypes;getAll()Ljava/lang/Iterable;"),require=2)
    private Iterable<?> aewindowprobe$empty() { return List.of(); }
}
