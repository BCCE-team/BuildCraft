package buildcraft.builders.snapshot;

import net.minecraft.resources.ResourceLocation;

/** Registry IDs stored in item and fluid snapshots. */
final class SnapshotRegistryIds {
    private SnapshotRegistryIds() { }

    static ResourceLocation parseRegistryId(String type, String id) {
        try {
            //? if <1.21.1 {
            return new ResourceLocation(id);
            //?} else {
            /*?
            return ResourceLocation.parse(id);
            ?*/
            //?}
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Invalid " + type + " registry ID '" + id + "'", e);
        }
    }
}
