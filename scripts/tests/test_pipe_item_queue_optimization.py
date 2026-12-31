"""Exercise the real delayed queue and client predecessor index without Minecraft."""
from pathlib import Path
import subprocess
import tempfile
import unittest

from source_config import target_ids
from source_lookup import read_materialized_java

ROOT = Path(__file__).resolve().parents[2]
JAVA = ROOT / 'source-shared/src/main/java'
PROBE = r'''package buildcraft.transport.pipe.flow;
import java.util.*;
import buildcraft.lib.misc.data.DelayedList;

public class QueueProbe {
    static void check(boolean value) { if (!value) throw new AssertionError(); }
    static void queue() {
        Random random = new Random(82431);
        DelayedList<Integer> actual = new DelayedList<>();
        List<List<Integer>> expected = new ArrayList<>();
        List<List<Integer>> live = actual.getAllElements();
        for (int step = 0; step < 100000; step++) {
            int op = random.nextInt(20);
            if (op < 9) {
                int delay = random.nextInt(160) - 5;
                actual.add(delay, step);
                delay = Math.max(0, delay);
                while (expected.size() <= delay) expected.add(new ArrayList<>());
                expected.get(delay).add(step);
            } else if (op < 16) {
                List<Integer> removed = expected.isEmpty() ? List.of() : expected.remove(0);
                List<Integer> result = actual.advance();
                check(result.equals(removed));
                if (!result.isEmpty()) result.add(-1); // Must not mutate a reused bucket.
            } else if (op == 16 && !expected.isEmpty()) {
                int i = random.nextInt(expected.size());
                check(live.remove(i).equals(expected.remove(i)));
            } else if (op == 17) {
                int i = random.nextInt(expected.size()+1);
                live.add(i, new ArrayList<>(List.of(step)));
                expected.add(i, new ArrayList<>(List.of(step)));
            } else if (op == 18 && !expected.isEmpty()) {
                int i = random.nextInt(expected.size());
                check(live.set(i, new ArrayList<>(List.of(step))).equals(expected.set(i, new ArrayList<>(List.of(step)))));
            } else if (op == 19) {
                live.clear(); expected.clear();
            }
            check(live == actual.getAllElements());
            check(actual.getMaxDelay() == expected.size() && live.equals(expected));
        }
        DelayedList<Integer> concurrent = DelayedList.createConcurrent();
        List<Thread> workers = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            final int base = i * 1000;
            workers.add(new Thread(() -> { for (int j = 0; j < 1000; j++) concurrent.add(j % 20, base+j); }));
        }
        workers.forEach(Thread::start);
        for (Thread worker : workers) try { worker.join(); } catch (InterruptedException e) { throw new AssertionError(e); }
        Set<Integer> collected = new HashSet<>();
        while (concurrent.getMaxDelay() > 0) collected.addAll(concurrent.advance());
        check(collected.size() == 4000);
    }
    static final class Segment {
        final int stack, colour, side;
        final long finish;
        final boolean predicted;
        boolean linked;
        Segment(Random r, long tick) {
            stack = r.nextInt(16); colour = r.nextInt(3); side = r.nextInt(6);
            finish = tick + r.nextInt(12); predicted = r.nextBoolean();
        }
    }
    static void index() {
        ClientPredecessorIndex<Segment> index = new ClientPredecessorIndex<>();
        DelayedList<Segment> queue = new DelayedList<>();
        Random random = new Random(92394);
        long tick = 0;
        for (int step = 0; step < 50000; step++) {
            switch (random.nextInt(6)) {
                case 0, 1, 2 -> {
                    Segment segment = new Segment(random, tick);
                    int delay = random.nextInt(32);
                    queue.add(delay, segment);
                    index.add(segment.stack, tick+delay, segment, queue.getAllElements().get(delay));
                }
                case 3 -> {
                    for (Segment segment : queue.advance()) index.remove(segment.stack, segment);
                    tick++;
                }
                default -> {
                    int stack = random.nextInt(16), colour = random.nextInt(3), side = random.nextInt(7)-1;
                    Segment expected = null;
                    List<Segment> bucket = null;
                    for (List<Segment> candidates : queue.getAllElements()) {
                        for (Segment candidate : candidates) {
                            if (candidate.linked || candidate.stack != stack || candidate.colour != colour
                                || (side >= 0 && candidate.side != side)) continue;
                            if (expected == null || candidate.finish < expected.finish) {
                                expected = candidate; bucket = candidates;
                            }
                        }
                    }
                    var match = index.claim(stack, s -> !s.linked && s.colour == colour && (side < 0 || s.side == side), s -> s.finish);
                    check(expected == null ? match == null : match != null && match.item() == expected && match.bucket() == bucket);
                    if (expected != null) {
                        expected.linked = true;
                        if (expected.predicted) match.bucket().remove(expected);
                    }
                }
            }
            if (step % 1000 == 999) { queue.clear(); index.clear(); }
        }
        queue.clear(); index.clear();
        for (int stack = 0; stack < 16; stack++) check(index.claim(stack, s -> true, s -> s.finish) == null);
    }
    static final class Moving {
        final boolean toCenter;
        final long start, finish;
        boolean linked, predicted;
        Moving(boolean toCenter, long start, int duration) {
            this.toCenter = toCenter; this.start = start; finish = start + duration;
        }
    }
    static final class Flow {
        final DelayedList<Moving> queue = new DelayedList<>();
        final ClientPredecessorIndex<Moving> index = new ClientPredecessorIndex<>();
        long tick;
        void add(int delay, Moving item) {
            queue.add(delay, item);
            index.add(0, tick + delay, item, queue.getAllElements().get(delay));
        }
        Moving claim(boolean toCenter) {
            var match = index.claim(0, item -> !item.linked && item.toCenter == toCenter, item -> item.finish);
            if (match == null) return null;
            match.item().linked = true;
            if (match.item().predicted) match.bucket().remove(match.item());
            return match.item();
        }
        void advance() {
            List<Moving> done = new ArrayList<>(queue.advance());
            tick++;
            for (Moving item : done) index.remove(0, item);
            for (Moving item : done) {
                if (item.linked || item.predicted) continue;
                item.predicted = true;
                add(3, item);
            }
        }
        int size() { return queue.getAllElements().stream().mapToInt(List::size).sum(); }
    }
    /** Identical items circle a ring of pipes, scheduled like PipeFlowItems.scheduleClientItem. Returns the most
     * segments held at once. */
    static int crowdedRing(int cargo, boolean limited) {
        int pipes = 10, duration = 5;
        Random random = new Random(1);
        List<Flow> flows = new ArrayList<>();
        for (int i = 0; i < pipes; i++) flows.add(new Flow());
        int[] position = new int[cargo], phase = new int[cargo];
        for (int i = 0; i < cargo; i++) { position[i] = random.nextInt(pipes * 2); phase[i] = random.nextInt(duration); }
        int peak = 0;
        for (long now = 0; now < 2400; now++) {
            for (int i = 0; i < cargo; i++) {
                if (now % duration != phase[i]) continue;
                position[i] = (position[i] + 1) % (pipes * 2);
                int pipe = position[i] / 2;
                boolean toCenter = position[i] % 2 == 0;
                Moving previous = toCenter ? flows.get((pipe + pipes - 1) % pipes).claim(false) : flows.get(pipe).claim(true);
                long start = previous == null ? now + 1 : previous.finish;
                if (limited) start = ClientPredecessorIndex.limitStart(start, now);
                Moving item = new Moving(toCenter, start, duration);
                // The queue has already advanced this tick, so the next bucket is one tick closer.
                flows.get(pipe).add((int) Math.min(1200, Math.max(0, item.finish - now - 1)), item);
            }
            int held = 0;
            for (Flow flow : flows) { flow.advance(); held += flow.size(); }
            peak = Math.max(peak, held);
        }
        return peak;
    }
    static void crowded() {
        int cargo = 300;
        check(crowdedRing(cargo, true) <= cargo * 4);
        // Without the limit the same traffic must run away, or this test no longer covers the bug.
        check(crowdedRing(cargo, false) > cargo * 20);
        check(ClientPredecessorIndex.limitStart(101, 100) == 101);
        check(ClientPredecessorIndex.limitStart(98, 100) == 98);
        check(ClientPredecessorIndex.limitStart(5000, 100) == 100 + ClientPredecessorIndex.MAX_START_LEAD_TICKS);
    }
    public static void main(String[] args) { queue(); index(); crowded(); }
}
'''


class PipeItemQueueOptimization(unittest.TestCase):
    def test_java_queue_and_index_match_reference(self):
        with tempfile.TemporaryDirectory(prefix='bcce-item-queue-') as tmp:
            probe = Path(tmp) / 'QueueProbe.java'
            probe.write_text(PROBE, encoding='utf-8')
            subprocess.run(['javac', '--release', '17', '-d', tmp,
                            str(JAVA / 'buildcraft/lib/misc/data/DelayedList.java'),
                            str(JAVA / 'buildcraft/transport/pipe/flow/ClientPredecessorIndex.java'),
                            str(probe)], check=True)
            subprocess.run(['java', '-cp', tmp, 'buildcraft.transport.pipe.flow.QueueProbe'], check=True)

    def test_all_targets_keep_snapshot_and_handoff_invalidation(self):
        for target in target_ids():
            with self.subTest(target=target):
                flow = read_materialized_java(target, 'src/main/java/buildcraft/transport/pipe/flow/PipeFlowItems.java')
                renderer = read_materialized_java(target, 'src/main/java/buildcraft/transport/client/render/PipeFlowRendererItems.java')
                holder = read_materialized_java(target, 'src/main/java/buildcraft/transport/client/render/RenderPipeHolder.java')
                self.assertIn('flow.getClientItemsForRender()', renderer)
                self.assertIn('if (toRender.isEmpty()) return;', renderer)
                self.assertIn('return clientRenderSnapshot;', flow)
                self.assertIn('public List<TravellingItem> getAllItemsForRender()', flow)
                if 'clientRetained = ' in flow:
                    self.assertIn('if (clientRetained.removeIf(', flow)
                    self.assertIn('clientRetained.add(item);\n        clientRenderSnapshot = null;', flow)
                else:
                    self.assertIn('clientPredecessors.remove(item.clientStackId, item)', flow)
                    self.assertEqual(2, flow.count('trackClientSegment(item, CLIENT_PREDICTION_TICKS - 1);'))
                    self.assertIn('trackClientSegment(item, delay);', flow)
                    self.assertIn('match.bucket().remove(best);\n            clientRenderSnapshot = null;', flow)
                    self.assertIn('clientPredecessors.claim(stackId', flow)
                    self.assertIn('item.tickStarted = ClientPredecessorIndex.limitStart(start, now);', flow)
                if 'submitLegacyGeometry(' in holder:
                    self.assertIn('if (hasDynamicPluggables(tile))', holder)
                    self.assertIn('!tile.getWireManager().parts.isEmpty() || !tile.getWireManager().betweens.isEmpty()', holder)
