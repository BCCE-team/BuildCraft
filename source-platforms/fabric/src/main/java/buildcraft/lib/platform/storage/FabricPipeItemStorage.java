/* Copyright (c) 2026 BCCE contributors. MPL-2.0. */
package buildcraft.lib.platform.storage;

import java.util.Collections;
import java.util.Iterator;
import buildcraft.transport.pipe.flow.PipeItemInput;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.fabricmc.fabric.api.transfer.v1.transaction.TransactionContext;

/** Native Fabric endpoint backed by the item flow's snapshot journal. */
public final class FabricPipeItemStorage implements Storage<ItemVariant> {
    private final PipeItemInput input;

    public FabricPipeItemStorage(PipeItemInput input) { this.input = input; }
    @Override public boolean supportsInsertion() { return input.isAvailable(); }
    @Override public boolean supportsExtraction() { return false; }
    @Override public Iterator<StorageView<ItemVariant>> iterator() { return Collections.emptyIterator(); }
    @Override public long extract(ItemVariant variant, long amount, TransactionContext context) { return 0L; }
    @Override public long insert(ItemVariant variant, long amount, TransactionContext context) {
        if (variant.isBlank() || amount <= 0 || !supportsInsertion()) return 0L;
        int count = (int) Math.min(amount, Math.min(input.getSlotLimit(0), variant.toStack().getMaxStackSize()));
        try (Transaction nested = Transaction.openNested(context)) {
            int accepted = count - input.insertItem(0, variant.toStack(count), false).getCount();
            if (accepted > 0) nested.commit();
            return accepted;
        }
    }
}
