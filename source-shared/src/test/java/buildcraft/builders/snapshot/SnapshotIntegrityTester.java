package buildcraft.builders.snapshot;

import java.util.BitSet;
import java.util.Date;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Regression tests for the original key, before copy() can recompute it. */
public class SnapshotIntegrityTester {
    private static Template template() {
        Template value = new Template();
        value.size = new BlockPos(2, 2, 2);
        value.facing = Direction.NORTH;
        value.offset = BlockPos.ZERO;
        value.data = new BitSet(8);
        value.data.set(1);
        value.computeKey();
        return value;
    }

    @Test
    void validNamedTemplateSurvivesRoundTrip() throws Exception {
        Template original = template();
        Snapshot.Header header = new Snapshot.Header(original.key, UUID.randomUUID(), new Date(1234), "Test blueprint");
        original.key = new Snapshot.Key(original.key, header);
        Snapshot restored = SnapshotFileOperations.validatedCopy(Snapshot.readFromNBT(Snapshot.writeToNBT(original)));
        Assertions.assertNotNull(restored);
        Assertions.assertArrayEquals(original.key.hash, restored.key.hash);
        Assertions.assertEquals(header, restored.key.header);
    }

    @Test
    void editedContentWithoutHeaderIsRejected() {
        Template value = template();
        value.data.flip(2);
        Assertions.assertNull(SnapshotFileOperations.validatedCopy(value));
    }

    @Test
    void emptyOrForeignKeyIsRejected() {
        Template value = template();
        Template foreign = template();
        foreign.data.set(6);
        foreign.computeKey();
        value.key = foreign.key;
        Assertions.assertNull(SnapshotFileOperations.validatedCopy(value));
        value.key = new Snapshot.Key();
        Assertions.assertNull(SnapshotFileOperations.validatedCopy(value));
    }

    @Test
    void forgedOuterKeyWithCorrectHeaderIsRejected() {
        Template value = template();
        Snapshot.Header header = new Snapshot.Header(value.key, UUID.randomUUID(), new Date(1), "Honest name");
        Template foreign = template();
        foreign.data.set(6);
        foreign.computeKey();
        value.key = new Snapshot.Key(foreign.key, header);
        Assertions.assertNull(SnapshotFileOperations.validatedCopy(value));
    }

    @Test
    void editedNamedSnapshotHeadersDoNotNestOrRetainOldContentHash() throws Exception {
        Template value = template();
        UUID author = UUID.randomUUID();
        Snapshot.Header original = new Snapshot.Header(value.key, author, "Author",
            new Date(1234), "Original", false, true, false);
        value.key = new Snapshot.Key(value.key, original);

        for (int i = 0; i < 8; i++) {
            Template edited = value.copy();
            edited.data.flip(i);
            edited.computeKey();
            Snapshot.Header header = new Snapshot.Header(edited.key, author, "Author",
                new Date(1235 + i), "Edit " + i, false, true, false);
            Assertions.assertNull(header.key.header);
            Assertions.assertArrayEquals(edited.key.hash, header.key.hash);
            Assertions.assertFalse(((CompoundTag) header.serializeNBT().get("key")).contains("header"));

            FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
            try {
                header.writeToByteBuf(buffer);
                Assertions.assertEquals(header, new Snapshot.Header(buffer));
                Assertions.assertEquals(0, buffer.readableBytes());
            } finally {
                buffer.release();
            }
            edited.key = new Snapshot.Key(edited.key, header);
            value = (Template) SnapshotFileOperations.validatedCopy(
                Snapshot.readFromNBT(Snapshot.writeToNBT(edited)));
            Assertions.assertNotNull(value);
            Assertions.assertEquals(header, value.key.header);
        }
    }

    @Test
    void legacyNestedHeaderRecoversCurrentMetadataAndValidContentOnly() throws Exception {
        Template value = template();
        Snapshot.Header old = new Snapshot.Header(value.key, UUID.randomUUID(), new Date(1), "Old");
        value.data.flip(2);
        value.computeKey();
        Snapshot.Header current = new Snapshot.Header(value.key, UUID.randomUUID(), "New owner",
            new Date(2), "New", true, false, false);
        value.key = new Snapshot.Key(value.key, current);
        CompoundTag tag = Snapshot.writeToNBT(value);
        CompoundTag outerHeader = (CompoundTag) ((CompoundTag) tag.get("key")).get("header");
        CompoundTag innerKey = (CompoundTag) outerHeader.get("key");
        innerKey.put("header", old.serializeNBT());

        // The old Replacer created exactly this representation. It must be
        // readable, but the prior metadata does not become authoritative.
        Assertions.assertEquals(current, new Snapshot.Header(outerHeader));
        Snapshot restored = SnapshotFileOperations.validatedCopy(Snapshot.readFromNBT(tag));
        Assertions.assertNotNull(restored);
        Assertions.assertEquals(current, restored.key.header);
        Assertions.assertNull(restored.key.header.key.header);
        Assertions.assertArrayEquals(value.key.hash, restored.key.hash);

        // Migration cannot launder a wrong content hash, and must not parse
        // arbitrary retired header data.
        innerKey.put("header", new CompoundTag());
        Assertions.assertEquals(current, new Snapshot.Header(outerHeader));
        innerKey.putByteArray("hash", old.key.hash);
        Assertions.assertNull(SnapshotFileOperations.validatedCopy(Snapshot.readFromNBT(tag)));
    }

    @Test
    void nestedHeadersAreStillRejectedByNetworkDecoder() {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buffer.writeByteArray(template().key.hash);
            buffer.writeBoolean(true); // the nested key must not contain a header
            Assertions.assertThrows(DecoderException.class, () -> new Snapshot.Header(buffer));
        } finally {
            buffer.release();
        }
    }

}
