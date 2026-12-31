/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0.
 */
package buildcraft.transport.pipe.flow;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.function.ToLongFunction;

/** Client-only index for legacy packets without a stable visual transit ID. */
final class ClientPredecessorIndex<T> {
    record Entry<T>(T item, long due, List<T> bucket) {}

    /**
     * How far ahead of the current tick a client segment may start. One more than the four-tick hand-off prediction,
     * so a short packet stall still plays back without items doubling or vanishing.
     */
    static final int MAX_START_LEAD_TICKS = 5;

    private final Map<Integer, List<Entry<T>>> byStack = new HashMap<>();

    static long limitStart(long start, long now) {
        return Math.min(start, now + MAX_START_LEAD_TICKS);
    }

    void add(int stackId, long due, T item, List<T> bucket) {
        if (stackId < 0) return;
        byStack.computeIfAbsent(stackId, ignored -> new ArrayList<>()).add(new Entry<>(item, due, bucket));
    }

    void remove(int stackId, T item) {
        List<Entry<T>> entries = byStack.get(stackId);
        if (entries == null) return;
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).item() == item) {
                entries.remove(i);
                break;
            }
        }
        if (entries.isEmpty()) byStack.remove(stackId);
    }

    Entry<T> claim(int stackId, Predicate<T> matches, ToLongFunction<T> finishTick) {
        List<Entry<T>> entries = byStack.get(stackId);
        if (entries == null) return null;
        int best = -1;
        long earliestFinish = 0;
        long earliestDue = 0;
        for (int i = 0; i < entries.size(); i++) {
            Entry<T> entry = entries.get(i);
            if (!matches.test(entry.item())) continue;
            long finish = finishTick.applyAsLong(entry.item());
            // Preserve the old timing-wheel order for equal finishes, then insertion order within a bucket.
            if (best < 0 || finish < earliestFinish || (finish == earliestFinish && entry.due() < earliestDue)) {
                best = i;
                earliestFinish = finish;
                earliestDue = entry.due();
            }
        }
        if (best < 0) return null;
        Entry<T> result = entries.remove(best);
        if (entries.isEmpty()) byStack.remove(stackId);
        return result;
    }

    void clear() {
        byStack.clear();
    }
}
