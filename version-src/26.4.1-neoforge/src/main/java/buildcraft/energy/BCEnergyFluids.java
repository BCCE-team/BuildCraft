package buildcraft.energy;

import buildcraft.energy.event.ChristmasNames;

import buildcraft.lib.platform.registry.RegistryBinding;
import buildcraft.lib.platform.registry.BCRegistryEntry;
import buildcraft.lib.platform.registry.BCDeferredRegister;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import buildcraft.energy.fluid.BoatFluidPhysics;
import buildcraft.energy.fluid.BCFluidFlowTiming;
import buildcraft.energy.fluid.BCFluidFog;
import buildcraft.energy.fluid.BCFluidType;
import buildcraft.energy.fluid.BCLiquidBlock;
import buildcraft.lib.fluid.BCFluid;
import buildcraft.lib.fluid.FluidCompatRegistry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.SoundActions;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import buildcraft.lib.compat.RegistryCompat;

public final class BCEnergyFluids {
    public static final int COOL_TEM = 300;
    public static final int HOT_TEM = 400;
    public static final int SEARING_TEM = 500;
    public static final int[] TEMS = { COOL_TEM, HOT_TEM, SEARING_TEM };
    public static final String[] HEAT_NAMES = { "cool", "hot", "searing" };
    public static final int SPOUT_OIL_SPREAD_LIMIT = 5;

    public static final BCFluid[] crudeOil = new BCFluid[3];
    public static final BCFluid[] oilDistilled = new BCFluid[3];
    public static final BCFluid[] oilHeavy = new BCFluid[3];
    public static final BCFluid[] fuelMixedLight = new BCFluid[3];
    public static final BCFluid[] fuelMixedHeavy = new BCFluid[3];
    public static final BCFluid[] oilDense = new BCFluid[3];
    public static final BCFluid[] fuelGaseous = new BCFluid[3];
    public static final BCFluid[] fuelLight = new BCFluid[3];
    public static final BCFluid[] fuelDense = new BCFluid[3];
    public static final BCFluid[] oilResidue = new BCFluid[3];

    public static final List<BCFluid> allFluids = new ArrayList<>();

    private static final int[][] DATA = {
        // density, viscosity, boil, spread, tex light, tex dark, sticky, ignite, burn
        { 900, 2000, 3, 6, 0xFF505050, 0x05_05_05, 1, 10, 40 },
        { 1200, 4000, 3, 4, 0x10_0F_10, 0x42_10_42, 1, 0, 0 },
        { 850, 1800, 3, 6, 0xA0_8F_1F, 0x42_35_20, 1, 5, 5 },
        { 950, 1600, 3, 5, 0x87_6E_77, 0x42_24_24, 1, 7, 7 },
        { 750, 1400, 2, 8, 0xE4_AF_78, 0xB4_7F_00, 0, 7, 7 },
        { 600, 800, 2, 7, 0xFF_AF_3F, 0xE0_7F_00, 0, 30, 60 },
        { 700, 1000, 2, 7, 0xF2_A7_00, 0xC4_87_00, 0, 30, 60 },
        { 400, 600, 1, 8, 0xFF_FF_30, 0xE4_CF_00, 0, 60, 100 },
        { 650, 900, 1, 9, 0xF6_D7_00, 0xC4_B7_00, 0, 60, 100 },
        { 300, 500, 0, 10, 0xFA_F6_30, 0xE0_D9_00, 0, 100, 250 }
    };

    public static final List<BCFluidType> OIL_TYPE = new ArrayList<>();
    public static final List<BCRegistryEntry<BCFluid>> OIL_SOURCE = new ArrayList<>();
    public static final List<BCRegistryEntry<BucketItem>> OIL_BUCKET = new ArrayList<>();
    public static final List<BCRegistryEntry<LiquidBlock>> OIL_BLOCK = new ArrayList<>();
    public static BCRegistryEntry<BCFluid> SPOUT_OIL_SOURCE;
    public static BCRegistryEntry<BCFluid> SPOUT_OIL_FLOWING;
    public static BCRegistryEntry<LiquidBlock> SPOUT_OIL_BLOCK;

    public static final BCDeferredRegister<Fluid> FLUIDS = BCDeferredRegister.create("minecraft:fluid", BCEnergy.MODID);

    public static final TagKey<Fluid> IS_OIL = TagKey.create(
        Registries.FLUID, Identifier.fromNamespaceAndPath(BCEnergy.MODID, "is_oil")
    );
    public static final TagKey<Fluid> IS_FUEL = TagKey.create(
        Registries.FLUID, Identifier.fromNamespaceAndPath(BCEnergy.MODID, "is_fuel")
    );

    public static final String[] NAME = {
        "oil", "oil_residue", "oil_heavy", "oil_dense", "oil_distilled",
        "fuel_dense", "fuel_mixed_heavy", "fuel_light", "fuel_mixed_light", "fuel_gaseous"
    };

    private BCEnergyFluids() {
    }

    public static void registry(IEventBus bus) {
        registryFluid();
        BoatFluidPhysics.register();
        RegistryBinding.register(FLUIDS, bus);
    }

    public static void init() {
        int id = 0;
        id = copyTriple(crudeOil, id);
        id = copyTriple(oilResidue, id);
        id = copyTriple(oilHeavy, id);
        id = copyTriple(oilDense, id);
        id = copyTriple(oilDistilled, id);
        id = copyTriple(fuelDense, id);
        id = copyTriple(fuelMixedHeavy, id);
        id = copyTriple(fuelLight, id);
        id = copyTriple(fuelMixedLight, id);
        copyTriple(fuelGaseous, id);
        registerFluidCompatibility();
    }

    private static int copyTriple(BCFluid[] target, int index) {
        for (int heat = 0; heat < target.length; heat++) {
            target[heat] = OIL_SOURCE.get(index++).get();
        }
        return index;
    }

    private static void registerFluidCompatibility() {
        int index = 0;
        for (String name : NAME) {
            for (int heat = 0; heat < HEAT_NAMES.length; heat++) {
                String commonName = heat == 0 ? name : HEAT_NAMES[heat] + "_" + name;
                TagKey<Fluid> tag = TagKey.create(
                    Registries.FLUID, Identifier.fromNamespaceAndPath("c", commonName)
                );
                FluidCompatRegistry.registerCanonical(tag, OIL_SOURCE.get(index++).get());
            }
        }
        TagKey<Fluid> crudeOilTag = TagKey.create(
            Registries.FLUID, Identifier.fromNamespaceAndPath("c", "oil")
        );
        FluidCompatRegistry.registerCanonical(crudeOilTag, OIL_SOURCE.get(0).get(),
            Identifier.fromNamespaceAndPath(BCEnergy.MODID, "spout_oil"),
            Identifier.fromNamespaceAndPath(BCEnergy.MODID, "spout_oil_flowing"));
    }

    public static List<ItemStack> getCreativeTabItems() {
        List<ItemStack> items = new ArrayList<>(OIL_BUCKET.size());
        for (int index = 0; index < OIL_BUCKET.size(); index++) {
            if (OilIndustry.bucketEnabled(index)) items.add(OIL_BUCKET.get(index).get().getDefaultInstance());
        }
        return items;
    }

    private static void registryFluid() {
        for (int id = 0; id < NAME.length; id++) {
            defineFluids(DATA[id], NAME[id]);
        }
        defineSpoutOil();
    }

    private static void defineFluids(int[] data, String name) {
        for (int heat = 0; heat < HEAT_NAMES.length; heat++) {
            defineFluid(data, heat, name);
        }
    }

    private static void defineFluid(int[] data, int heat, String name) {
        int density = data[0];
        int baseViscosity = data[1];
        int boilPoint = data[2];
        boolean sticky = data[6] == 1;
        int igniteOdds = data[7];
        int burnOdds = data[8];

        String fullName = name + (heat == 0 ? "" : "_heat_" + heat);
        int tempAdjustedViscosity = baseViscosity * (4 - heat) / 4;
        int boilAdjustedDensity = density * (heat >= boilPoint ? -1 : 1);
        int fogColor = BCFluidFog.color(data[4], data[5], heat);
        float fogDistance = BCFluidFog.distance(boilAdjustedDensity);
        int tint = 0xFFFFFFFF;
        String texture = BCEnergy.MODID + ":blocks/fluids/" + name + "/" + HEAT_NAMES[heat];

        BCFluidType type = new BCFluidType(boilAdjustedDensity, tempAdjustedViscosity, 300 + 50 * heat,
            Identifier.parse(texture + "_still"),
            Identifier.parse(texture + "_flow"),
            tint, fogColor, fogDistance
        ).withChristmasPetroleum(name, heat);

        FluidReferences refs = new FluidReferences();
        Supplier<BCFluid> source = () -> refs.source.get();

        BCRegistryEntry<BucketItem> bucket = RegistryCompat.registerItem(BCEnergy.ITEMS,
            name + "/" + HEAT_NAMES[heat] + "_bucket",
            () -> new BucketItem(source.get(), RegistryCompat.itemProperties(new Item.Properties()).stacksTo(1).craftRemainder(Items.BUCKET)) {
                public net.minecraft.network.chat.Component getName(ItemStack stack) {
                    var festive = ChristmasNames.festiveBucketName(name, heat);
                    if (festive != null) return festive;
                    String classic = OilIndustry.classicBucketName(name, heat);
                    return classic == null ? super.getName(stack) : net.minecraft.network.chat.Component.translatable(classic);
                }
            }
        );
        BCRegistryEntry<LiquidBlock> block = RegistryCompat.registerBlock(BCEnergyBlocks.BLOCKS, fullName, () -> new BCLiquidBlock(
            source.get(),
            RegistryCompat.blockProperties(BlockBehaviour.Properties.of())
                .overrideDescription("fluid_type.buildcraftenergy." + fullName)
                .mapColor(MapColor.COLOR_BLACK)
                .replaceable()
                .noCollision()
                .strength(100.0F)
                .noLootTable()
                .liquid()
                .pushReaction(PushReaction.POPPED),
            sticky,
            igniteOdds,
            burnOdds
        ));

        Fluid.Properties properties = Fluid.Properties.of()
            .bucketItem(net.minecraft.resources.ResourceKey.create(Registries.ITEM, bucket.getId()))
            .descriptionId("fluid_type.buildcraftenergy." + fullName)
            .supportsBoating(boilAdjustedDensity > 0)
            .sound(SoundActions.BUCKET_FILL, SoundEvents.BUCKET_FILL)
            .sound(SoundActions.BUCKET_EMPTY, SoundEvents.BUCKET_EMPTY)
            .soundEvent(SoundEvents.BUCKET_FILL)
            .explosionResistance(100F).drag(0.8F);
        int tickDelay = BCFluidFlowTiming.worldTickDelay(boilAdjustedDensity, tempAdjustedViscosity, heat);
        refs.source = FLUIDS.register(fullName, () -> new BCFluid(properties, block, type, tickDelay).setHeat(heat));

        OIL_TYPE.add(type);
        OIL_SOURCE.add(refs.source);
        OIL_BUCKET.add(bucket);
        OIL_BLOCK.add(block);
    }


    private static void defineSpoutOil() {
        FluidReferences refs = new FluidReferences();
        Supplier<BCFluid> source = () -> refs.source.get();
        SPOUT_OIL_BLOCK = RegistryCompat.registerBlock(BCEnergyBlocks.BLOCKS, "spout_oil", () -> new BCLiquidBlock(
            source.get(),
            RegistryCompat.blockProperties(BlockBehaviour.Properties.of())
                .overrideDescription("fluid_type.buildcraftenergy.oil")
                .mapColor(MapColor.COLOR_BLACK)
                .replaceable()
                .noCollision()
                .strength(100.0F)
                .noLootTable()
                .liquid()
                .pushReaction(PushReaction.POPPED),
            true, 10, 40
        ));
        Fluid.Properties properties = Fluid.Properties.of()
            .bucketItem(net.minecraft.resources.ResourceKey.create(Registries.ITEM, OIL_BUCKET.get(0).getId()))
            .descriptionId("fluid_type.buildcraftenergy.oil")
            .supportsBoating(true).soundEvent(SoundEvents.BUCKET_FILL)
            .sound(SoundActions.BUCKET_FILL, SoundEvents.BUCKET_FILL)
            .sound(SoundActions.BUCKET_EMPTY, SoundEvents.BUCKET_EMPTY)
            .explosionResistance(100F).drag(0.8F);
        refs.source = FLUIDS.register("spout_oil", () ->
            new BCFluid(properties, SPOUT_OIL_BLOCK, OIL_TYPE.get(0), 30)
                .setHeat(0).setMaxSourceSpreadDistance(SPOUT_OIL_SPREAD_LIMIT));
        SPOUT_OIL_SOURCE = refs.source;
        SPOUT_OIL_FLOWING = refs.source; // Both states share the registered fluid.
    }
    private static final class FluidReferences {
        private BCRegistryEntry<BCFluid> source;
    }
}
