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
    public static void main(String[] args) { queue(); index(); }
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
                if 'submitLegacyGeometry(' in holder:
                    self.assertIn('if (hasDynamicPluggables(tile))', holder)
                    self.assertIn('!tile.getWireManager().parts.isEmpty() || !tile.getWireManager().betweens.isEmpty()', holder)
