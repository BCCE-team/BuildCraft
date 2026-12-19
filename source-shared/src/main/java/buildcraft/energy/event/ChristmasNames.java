package buildcraft.energy.event;

import java.util.function.Supplier;

import buildcraft.energy.OilIndustry;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.TranslatableContents;

/** The original BuildCraft 7.99.14 display aliases, without changing registry IDs or language tables. */
public final class ChristmasNames {
    private static final String PREFIX = "buildcraft.christmas.";
    private static final String ENERGY = "buildcraftenergy";
    private static final String ENGINE = "buildcraft.christmas.tile.engineIron.name";

    private ChristmasNames() {}

    public static String engineNameKey(String normalKey) {
        if (!ChristmasMode.isActive()) return normalKey;
        return switch (normalKey) {
            case "block.buildcraftcore.engine_iron",
                 "item.buildcraftenergy.engine_iron",
                 "item.buildcraftenergy.engine_iron_iron" -> ENGINE;
            default -> normalKey;
        };
    }

    /** Respect a custom stack's item-name component; only remap the canonical name. */
    public static Component engineItemName(Component name) {
        if (name.getContents() instanceof TranslatableContents contents) {
            String key = engineNameKey(contents.getKey());
            if (!key.equals(contents.getKey())) return Component.translatable(key).withStyle(name.getStyle());
        }
        return name;
    }

    public static Component fluidName(String namespace, String path, Supplier<? extends Component> fallback) {
        var festive = festiveFluidName(namespace, path);
        return festive == null ? fallback.get() : festive;
    }

    public static MutableComponent festiveFluidDescription(String description) {
        if (!ChristmasMode.isActive()) return null;
        for (String prefix : new String[] {"fluid_type." + ENERGY + ".", "fluid." + ENERGY + ".", "block." + ENERGY + "."}) {
            if (description.startsWith(prefix)) return festiveFluidName(ENERGY, description.substring(prefix.length()));
        }
        return null;
    }

    public static MutableComponent festiveFluidName(String namespace, String path) {
        if (!ChristmasMode.isActive() || !ENERGY.equals(namespace)) return null;
        String base = path.endsWith("_flowing") ? path.substring(0, path.length() - 8) : path;
        int heat = 0;
        if (base.endsWith("_heat_1") || base.endsWith("_heat_2")) {
            heat = base.charAt(base.length() - 1) - '0';
            base = base.substring(0, base.length() - 7);
        }
        if (base.equals("spout_oil") || base.equals("classic.oil")) base = "oil";
        if (base.equals("classic.fuel") || (base.equals("fuel_dense") && heat == 0 && OilIndustry.classic())) {
            base = "fuel";
        }
        return chocolateWithTemperature(base, heat);
    }

    public static MutableComponent festiveBucketName(String fluid, int heat) {
        if (!ChristmasMode.isActive()) return null;
        String base = fluid.equals("fuel_dense") && heat == 0 && OilIndustry.classic() ? "fuel" : fluid;
        var festive = chocolateWithTemperature(base, heat);
        return festive == null ? null : Component.translatable(PREFIX + "bucket", festive);
    }

    private static MutableComponent chocolateWithTemperature(String base, int heat) {
        return switch (base) {
            case "oil", "oil_residue", "oil_heavy", "oil_dense", "oil_distilled", "fuel",
                 "fuel_dense", "fuel_light", "fuel_mixed_heavy", "fuel_mixed_light", "fuel_gaseous" ->
                Component.translatable(PREFIX + "buildcraft.fluid.heat_" + heat,
                    Component.translatable(PREFIX + "fluid." + base));
            default -> null;
        };
    }
}
