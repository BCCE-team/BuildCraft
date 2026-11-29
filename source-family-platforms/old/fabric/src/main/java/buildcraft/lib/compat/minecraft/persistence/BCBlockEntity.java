package buildcraft.lib.compat.minecraft.persistence;

import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Vanilla persistence boundary for modern BCCE machines. Subclasses override BC hooks,
 * never version-dependent vanilla serialization signatures. Existing save layouts are retained:
 * flat on 1.21.1; common data at the root and machine data in bc_legacy on 1.21.11.
 * Pipe holders opt into root data because their already-shipped 1.21.11 format is flat.
 */
public abstract class BCBlockEntity extends BlockEntity {
    private static final String MACHINE_DATA = "bc_legacy";
    @Nullable private HolderLookup.Provider persistenceRegistries;

    protected BCBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    protected void readCommonData(BCValueInput input) {}
    protected void writeCommonData(BCValueOutput output) {}
    protected void readData(BCValueInput input) {}
    protected void writeData(BCValueOutput output) {}
    protected boolean storesMachineDataAtRoot() { return false; }
    protected boolean requiresPersistenceRegistries() { return true; }

    /** Fabric vanilla update tags enter through the normal loading hook. */
    protected boolean readClientRenderUpdate(CompoundTag tag, HolderLookup.Provider registries) { return false; }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        HolderLookup.Provider registries=level==null?buildcraft.lib.misc.ItemStackUtil.getActiveRegistryProvider():level.registryAccess();
        persistenceRegistries = registries;
        if (level != null && level.isClientSide && readClientRenderUpdate(tag, registries)) return;
        BCValueInput input = new BCValueInput(tag, registries);
        readCommonData(input);
        readData(input);
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        HolderLookup.Provider registries=level==null?buildcraft.lib.misc.ItemStackUtil.getActiveRegistryProvider():level.registryAccess();
        persistenceRegistries = registries;
        BCValueOutput output = new BCValueOutput(tag, registries);
        writeCommonData(output);
        writeData(output);
    }
}
