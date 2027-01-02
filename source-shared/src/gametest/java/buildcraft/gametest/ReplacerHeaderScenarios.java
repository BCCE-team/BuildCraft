package buildcraft.gametest;

import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Date;
import java.util.UUID;

import buildcraft.builders.BCBuildersBlocks;
import buildcraft.builders.BCBuildersItems;
import buildcraft.builders.internal.schematic.legacy.ISchematicBlock;
import buildcraft.builders.internal.schematic.legacy.SchematicBlockContext;
import buildcraft.builders.item.ItemSchematicSingle;
import buildcraft.builders.item.ItemSnapshot;
import buildcraft.builders.snapshot.Blueprint;
import buildcraft.builders.snapshot.GlobalSavedDataSnapshots;
import buildcraft.builders.snapshot.SchematicBlockManager;
import buildcraft.builders.snapshot.Snapshot;
import buildcraft.builders.snapshot.SnapshotCreationPersistence;
import buildcraft.builders.snapshot.SnapshotFileOperations;
import buildcraft.builders.tile.TileReplacer;
import buildcraft.lib.internal.enums.EnumSnapshotType;
//? if >=1.21 {
import buildcraft.lib.misc.ItemStackUtil;
//? }
import buildcraft.lib.nbt.NbtSquisher;
import buildcraft.transport.BCTransportPipes;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;

public final class ReplacerHeaderScenarios {
    private ReplacerHeaderScenarios() {}
    public static void replacerEditsNamedPipeBlueprint(GameTestHelper helper) throws Exception {
        run(helper, false);
    }

    public static void replacerRecoversPreviouslyBrokenPipeBlueprint(GameTestHelper helper) throws Exception {
        run(helper, true);
    }

    private static void run(GameTestHelper helper, boolean legacy) throws Exception {
        BlockPos cobblePos = new BlockPos(1, 1, 1);
        BlockPos goldPos = new BlockPos(3, 1, 1);
        BlockPos replacerPos = new BlockPos(5, 1, 1);
        PipeGameTestSupport.placePipe(helper, cobblePos, BCTransportPipes.cobbleItem);
        PipeGameTestSupport.placePipe(helper, goldPos, BCTransportPipes.goldItem);
        helper.setBlock(replacerPos, BCBuildersBlocks.REPLACER.get().defaultBlockState());
        TileReplacer replacer = (TileReplacer) GameTestCompat.getBlockEntity(helper, replacerPos);
        ISchematicBlock cobble = capture(helper, cobblePos);
        ISchematicBlock gold = capture(helper, goldPos);

        int pipeCount = legacy ? 3 : 2;
        Blueprint before = new Blueprint();
        before.size = new BlockPos(pipeCount, 1, 1);
        before.facing = Direction.NORTH;
        before.offset = BlockPos.ZERO;
        before.palette.add(cobble);
        before.data = new int[pipeCount];
        before.computeKey();

        UUID author = UUID.randomUUID();
        Snapshot.Header header = new Snapshot.Header(before.key, author, "Previous author",
            new Date(1234), "Before", false, true, false);
        ItemStack blueprintItem = ItemSnapshot.getUsed(EnumSnapshotType.BLUEPRINT, header);

        if (legacy) {
            // Recreate the exact malformed metadata saved by the old Replacer:
            // a new content hash and header, with another header inside its key.
            CompoundTag malformed = header.serializeNBT();
            ((CompoundTag) malformed.get("key")).put("header", new CompoundTag());
            //? if >=1.21 {
            CompoundTag itemData = ItemStackUtil.getCustomDataOrNull(blueprintItem);
            itemData.put("header", malformed);
            ItemStackUtil.setCustomData(blueprintItem, itemData);
            //? } else {
            /*?
            CompoundTag itemData = blueprintItem.getOrCreateTag();
            itemData.put("header", malformed);
            blueprintItem.setTag(itemData);
            ?*/
            //? }

            before.key = new Snapshot.Key(before.key, header);
            CompoundTag rawSnapshot = Snapshot.writeToNBT(before);
            ((CompoundTag) rawSnapshot.get("key")).put("header", malformed);
            Path dir = helper.getLevel().getServer().getWorldPath(LevelResource.ROOT)
                .resolve("buildcraft/blueprints/server");
            Files.createDirectories(dir);
            try (OutputStream out = Files.newOutputStream(dir.resolve(before.key + ".bcnbt"))) {
                NbtSquisher.squishVanilla(rawSnapshot, out);
            }
            require(helper, header.equals(ItemSnapshot.getHeader(blueprintItem)), "Legacy GUI item header was not repaired");
        } else {
            SnapshotCreationPersistence.persist(helper.getLevel(), before, header);
        }

        replacer.invSnapshot.setStackInSlot(0, blueprintItem);
        replacer.invSchematicFrom.setStackInSlot(0, pattern(cobble));
        replacer.invSchematicTo.setStackInSlot(0, pattern(gold));
        replacer.doReplace("After");
        ItemStack afterStack = replacer.invSnapshot.getStackInSlot(0);
        Snapshot.Header after = ItemSnapshot.getHeader(afterStack); // same reader as the GUI
        require(helper, after != null && "After".equals(after.name), "Replacer did not write the named result");
        require(helper, after.key.header == null, "Replacer retained nested metadata in result");
        require(helper, !Arrays.equals(header.key.hash, after.key.hash), "Replacer did not compute a new hash");
        require(helper, !after.allowCreative && after.canRotate && !after.canExcavate, "Blueprint flags changed");

        try (FriendlyByteBufHandle handle = new FriendlyByteBufHandle()) {
            after.writeToByteBuf(handle.buffer);
            require(helper, after.equals(new Snapshot.Header(handle.buffer)), "Header network round trip changed result");
        }
        Snapshot result = GlobalSavedDataSnapshots.getSnapshotForConstruction(helper.getLevel(), after.key);
        require(helper, result instanceof Blueprint, "Replaced blueprint could not be reloaded from world storage");
        Blueprint blueprint = (Blueprint) result;
        require(helper, blueprint.countMatchingSchematic(gold) == pipeCount, "Gold pipes missing from replaced blueprint");
        require(helper, blueprint.countMatchingSchematic(cobble) == 0, "Original cobblestone pipes remained");
        require(helper, SnapshotFileOperations.validatedCopy(Snapshot.readFromNBT(Snapshot.writeToNBT(blueprint))) != null,
            "Replacement did not survive complete snapshot NBT round trip");
        require(helper, ItemSchematicSingle.isValidUsed(replacer.invSchematicFrom.getStackInSlot(0))
            && ItemSchematicSingle.isValidUsed(replacer.invSchematicTo.getStackInSlot(0)), "Reusable schematics were consumed");

        // A second replacement must work too; no cumulative header chain.
        replacer.invSchematicFrom.setStackInSlot(0, pattern(gold));
        replacer.invSchematicTo.setStackInSlot(0, pattern(cobble));
        replacer.doReplace("Back");
        Snapshot.Header back = ItemSnapshot.getHeader(replacer.invSnapshot.getStackInSlot(0));
        require(helper, back != null && "Back".equals(back.name) && back.key.header == null, "Repeated replacement failed");
        require(helper, Arrays.equals(header.key.hash, back.key.hash), "Returning to original blocks changed content hash");
        helper.succeed();
    }

    private static ISchematicBlock capture(GameTestHelper helper, BlockPos relative) {
        BlockPos absolute = helper.absolutePos(relative);
        BlockState state = helper.getLevel().getBlockState(absolute);
        return SchematicBlockManager.getSchematicBlock(new SchematicBlockContext(
            helper.getLevel(), absolute, absolute, state, state.getBlock()));
    }

    private static ItemStack pattern(ISchematicBlock schematic) {
        ItemStack stack = new ItemStack(BCBuildersItems.SCHEMATIC_SINGLE.get());
        CompoundTag data = new CompoundTag();
        data.put(ItemSchematicSingle.NBT_KEY, SchematicBlockManager.writeToNBT(schematic));
        //? if >=1.21 {
        ItemStackUtil.setCustomData(stack, data);
        //? } else {
        /*?
        stack.setTag(data);
        ?*/
        //? }
        return stack;
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) helper.fail(message);
    }

    private static final class FriendlyByteBufHandle implements AutoCloseable {
        final FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        @Override public void close() { buffer.release(); }
    }
}
