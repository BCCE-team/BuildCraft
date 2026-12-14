package buildcraft.energy.fluid;

import buildcraft.api.v2.energy.MjAmount;
import buildcraft.api.v2.fuels.EnergyFluidService;
import buildcraft.api.v2.fuels.FluidSelector;
import buildcraft.api.v2.fuels.FuelProfile;
import buildcraft.api.v2.reload.DefinitionProvenance;
import net.minecraft.resources.ResourceLocation;

/** Optional PneumaticCraft: Repressurized combustion fuels; no external classes are linked. */
public final class PneumaticCraftFluidCompat {
    private static final DefinitionProvenance PROVENANCE =
        new DefinitionProvenance("buildcraftcompat", "pneumaticcraft-fluids", 0);
    private static final long BASE_POWER_PER_TICK = 4 * MjAmount.MICRO_MJ_PER_MJ;
    // Nominal Pneumatic Dynamo: 40 FE per 100 mL of air, at the standard 10 FE/MJ ratio.
    private static final long MICRO_MJ_PER_ML_AIR = MjAmount.MICRO_MJ_PER_MJ / 25;

    private PneumaticCraftFluidCompat() {}

    /** Called once during energy recipe setup. Only existing source-fluid IDs are accepted. */
    public static void register(EnergyFluidService service) {
        // Default PNC fuel quality (mL air per mB) and relative burn rate (percent).
        // Anchor the burn rate to 4 MJ/t; preserve the nominal total energy independently.
        fuel(service, "diesel", 1_000, 80);
        fuel(service, "kerosene", 1_100, 100);
        fuel(service, "gasoline", 1_500, 150);
        fuel(service, "lpg", 1_800, 125);
    }

    private static void fuel(EnergyFluidService service, String name, int airPerMilliBucket, int burnRatePercent) {
        ResourceLocation fluid = ResourceLocation.tryParse("pneumaticcraft:" + name);
        if (!exists(fluid)) return;
        long power = BASE_POWER_PER_TICK * burnRatePercent / 100;
        long energyPerBucket = airPerMilliBucket * 1_000L * MICRO_MJ_PER_ML_AIR;
        int ticksPerBucket = Math.toIntExact(energyPerBucket / power);
        service.register(ResourceLocation.tryParse("buildcraftcompat:pneumaticcraft/fuel/" + name),
            FuelProfile.clean(FluidSelector.fluid(fluid), power, ticksPerBucket), PROVENANCE);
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
