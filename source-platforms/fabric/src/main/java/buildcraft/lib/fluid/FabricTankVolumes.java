package buildcraft.lib.fluid;

import buildcraft.api.v2.fluid.FluidAmount;
import buildcraft.api.v2.fluid.FluidVolume;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.minecraft.core.HolderLookup;

/** Common conversion for Fabric tank and tank-manager transaction views. */
final class FabricTankVolumes {
    private FabricTankVolumes() { }

    static FluidVolume apiVolume(FluidVariant variant, long milliBuckets, HolderLookup.Provider registries) {
        if (variant == null || variant.isBlank() || milliBuckets <= 0) return FluidVolume.empty();
        var decoded = FabricFluidVariants.toApi(variant, registries).orElse(null);
        if (decoded == null) return FluidVolume.empty();
        return FabricFluidCompatRegistry.canonicalize(
            FluidVolume.of(decoded, FluidAmount.of(milliBuckets)));
    }
}
