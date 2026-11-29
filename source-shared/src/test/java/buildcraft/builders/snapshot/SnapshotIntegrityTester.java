package buildcraft.builders.snapshot;

import java.util.BitSet;
import java.util.Date;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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
}
