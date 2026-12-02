package buildcraft.lib.internal.api.v2;

import buildcraft.api.v2.BuildCraftApi;
import buildcraft.lib.balance.BalanceConfig;
import buildcraft.api.v2.BuildCraftRegistries;
import buildcraft.api.v2.energy.MjAmount;
import buildcraft.api.v2.machine.BuiltInMachineProperties;
import buildcraft.api.v2.machine.MachineProperty;
import buildcraft.api.v2.machine.MachineType;
import java.util.Objects;
import net.minecraft.resources.ResourceLocation;

/**
 * Internal bridge from BCCE machine implementations to their authoritative API 2
 * archetype definitions. Defaults remain centralized in the public machine definitions.
 */
public final class MachineDefinitionLookup {
    private MachineDefinitionLookup() {}

    public static MachineType type(ResourceLocation id) {
        return BuildCraftApi.registry(BuildCraftRegistries.MACHINE_TYPES).get(Objects.requireNonNull(id, "id"));
    }

    public static <T> T property(ResourceLocation id, MachineProperty<T> property, T fallback) {
        MachineType type = type(id);
        return type == null ? fallback : type.propertyOrDefault(property, fallback);
    }

    public static long maxInputMicroMj(ResourceLocation id, long fallback) {
        long base = property(id, BuiltInMachineProperties.MAX_MJ_INPUT_PER_TICK, MjAmount.ofMicro(fallback)).microMj();
        if (fallback <= 0 || base <= 0) return base;
        double configured = BalanceConfig.machine(id.toString(), "max_work_mj_per_tick", fallback / 1_000_000.0);
        return Math.max(1L, Math.round(base * (configured / (fallback / 1_000_000.0))));
    }

    public static long capacityMicroMj(ResourceLocation id, long fallback) {
        long base = property(id, BuiltInMachineProperties.MJ_CAPACITY, MjAmount.ofMicro(fallback)).microMj();
        if (fallback <= 0 || base <= 0) return base;
        double configured = BalanceConfig.machine(id.toString(), "battery_capacity_mj", fallback / 1_000_000.0);
        return Math.max(1L, Math.round(base * (configured / (fallback / 1_000_000.0))));
    }

    public static double workSpeedMultiplier(ResourceLocation id) {
        return property(id, BuiltInMachineProperties.WORK_SPEED_MULTIPLIER, 1.0)
            * BalanceConfig.machine(id.toString(), "work_speed_multiplier", 1.0);
    }

    public static double energyCostMultiplier(ResourceLocation id) {
        return property(id, BuiltInMachineProperties.ENERGY_COST_MULTIPLIER, 1.0)
            * BalanceConfig.machine(id.toString(), "energy_cost_multiplier", 1.0);
    }

    public static boolean chunkLoading(ResourceLocation id, boolean fallback) {
        return property(id, BuiltInMachineProperties.CHUNK_LOADING, fallback);
    }
}
