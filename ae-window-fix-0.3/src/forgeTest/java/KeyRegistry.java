package probe;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Only the synthetic registry lookup is substituted. Keep AEKey and GTL's real NBT codecs. */
@Mixin(value=AEKey.class, remap=false)
abstract class KeyRegistry {
    @Redirect(method="fromTagGeneric", at=@At(value="INVOKE", target="Lappeng/api/stacks/AEKeyTypes;get(Lnet/minecraft/resources/ResourceLocation;)Lappeng/api/stacks/AEKeyType;"))
    private static AEKeyType probe$lookup(ResourceLocation id) {
        if (!id.equals(validation.NbtProbe.TYPE.getId())) throw new AssertionError("Unexpected key type");
        return validation.NbtProbe.TYPE;
    }
}
