package buildcraft.energy.fluid;

import buildcraft.api.v2.energy.MjAmount;
import buildcraft.api.v2.fuels.CoolantProfile;
import buildcraft.api.v2.fuels.EnergyFluidService;
import buildcraft.api.v2.fuels.FluidSelector;
import buildcraft.api.v2.fuels.FuelProfile;
import buildcraft.api.v2.reload.DefinitionProvenance;
import net.minecraft.resources.ResourceLocation;

/** Optional Forestry CE fuels and liquid coolant. No Forestry classes are linked. */
public final class ForestryFluidCompat {
    private static final DefinitionProvenance PROVENANCE =
        new DefinitionProvenance("buildcraftcompat", "forestry-fluids", 0);

    private ForestryFluidCompat() {}

    /** Called once during energy recipe setup, after the fluid registry is populated. */
    public static void register(EnergyFluidService service) {
        // Forestry's nominal FE fuel values at the standard BC ratio of 10 FE = 1 MJ.
        // Keep the balance in MJ, independent of the configured FE conversion rate.
        fuel(service, "bio_ethanol", 4, 15_000);
        fuel(service, "ethanol", 4, 15_000);
        fuel(service, "biomass", 5, 2_500);
        fuel(service, "seed_oil", 3, 2_500);
        fuel(service, "honey", 2, 2_500);
        fuel(service, "juice", 1, 2_500);
        fuel(service, "fruit_juice", 1, 2_500);

        // Forestry's crushed ice has ten times the cooling capacity of water.
        coolant(service, "ice");
        coolant(service, "crushed_ice");
    }

    private static void fuel(EnergyFluidService service, String name, int mjPerTick, int ticksPerBucket) {
        ResourceLocation fluid = ResourceLocation.tryParse("forestry:" + name);
        if (!exists(fluid)) return;
        service.register(ResourceLocation.tryParse("buildcraftcompat:forestry/fuel/" + name),
            FuelProfile.clean(FluidSelector.fluid(fluid), mjPerTick * MjAmount.MICRO_MJ_PER_MJ, ticksPerBucket),
            PROVENANCE);
    }

    private static void coolant(EnergyFluidService service, String name) {
        ResourceLocation fluid = ResourceLocation.tryParse("forestry:" + name);
        if (!exists(fluid)) return;
        service.register(ResourceLocation.tryParse("buildcraftcompat:forestry/coolant/" + name),
            CoolantProfile.constant(FluidSelector.fluid(fluid), 0.023), PROVENANCE);
    }

    private static boolean exists(ResourceLocation id) {
        //? if <1.19.3 {
        return net.minecraft.core.Registry.FLUID.containsKey(id);
        //?} else {
        /*?
        return net.minecraft.core.registries.BuiltInRegistries.FLUID.containsKey(id);
        ?*/
        //?}
    }
}
