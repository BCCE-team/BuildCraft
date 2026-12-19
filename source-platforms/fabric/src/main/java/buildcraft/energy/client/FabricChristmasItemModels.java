package buildcraft.energy.client;

//? if <1.21.9 {
import buildcraft.energy.BCEnergyBlocks;
import buildcraft.energy.BCEnergyFluids;
//?} else {
import buildcraft.lib.platform.client.PlatformClientRegistration;
//?}

/** On Fabric the combustion engine and the vanilla-masked buckets share one seasonal predicate. */
final class FabricChristmasItemModels {
    private FabricChristmasItemModels() {}

    static void bootstrap() {
//? if <1.21.9 {
        ChristmasItemModels.register(BCEnergyBlocks.ENGINE_IRON_ITEM.get());
        for (var bucket : BCEnergyFluids.OIL_BUCKET) {
            ChristmasItemModels.register(bucket.get());
        }
//?} else {
        ChristmasItemModels.register(PlatformClientRegistration.rangeProperties());
//?}
    }
}
