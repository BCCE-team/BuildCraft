#!/usr/bin/env python3
"""BC8 client piston regression: a single rest tick and no network-induced phase rewinds."""
from pathlib import Path
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
HELPER = ROOT / 'source-shared/src/main/java/buildcraft/lib/engine/ClientPistonAnimation.java'
LAYERS = (
    'source-families/26.X', 'source-platforms/forge', 'source-platforms/neoforge',
    'source-family-platforms/old/fabric', 'source-family-platforms/26.X/fabric',
    'source-family-platforms/1.21.X/fabric', 'source-downports/1.21.X/1.21.1/fabric',
)
ENGINE = 'src/main/java/buildcraft/lib/engine/TileEngineBase_BC8.java'
PROBE = r"""
package buildcraft.lib.engine;

import java.util.ArrayDeque;
import java.util.Random;

public final class ClientPistonAnimationProbe {
    static int checks;
    static void check(boolean ok, String message) {
        checks++;
        if (!ok) throw new AssertionError(message);
    }
    static void equal(float a, float b, String message) {
        check(Float.floatToIntBits(a) == Float.floatToIntBits(b), message + ": " + a + " != " + b);
    }
    static float height(float phase) {
        return 2F * Math.min(phase, 1F - phase);
    }
    // Same wrapping interpolation as TileEngineBase_BC8#getProgressClient.
    static float render(float old, float now, float partial) {
        if (old > 0.5F && now < 0.5F) now += 1F;
        return height((old * (1F - partial) + now * partial) % 1F);
    }
    static void checkTransition(float old, float now, double speed) {
        check(now >= 0F && now < 1F && Float.isFinite(now), "phase bounds");
        if (now < old) check(now == 0F && old > 0.5F, "phase rewound mid-stroke");
        double advance = now < old ? 1.0 - old : now - old;
        check(advance <= speed * 1.125 + 0.000002, "overspeed or phase jump");
        equal(render(old, now, 0F), height(old), "frame start");
        check(Math.abs(render(old, now, 1F) - height(now)) < 0.000002F, "frame end");
        float previous = render(old, now, 0F);
        for (int frame = 1; frame <= 8; frame++) {
            float value = render(old, now, frame / 8F);
            check(Math.abs(value - previous) <= 2 * speed * 1.125 / 8 + 0.000002,
                "visible frame jump");
            if (old == 0F && now == 0F) equal(value, 0F, "bottom stays still");
            previous = value;
        }
    }
    static void steady(double speed) {
        ClientPistonAnimation animation = new ClientPistonAnimation();
        float phase = animation.synchronize(0F, 0F, true);
        float server = 0F;
        boolean serverPause = false;
        int cycles = 0;
        for (int tick = 0; tick < 2000; tick++) {
            float old = phase;
            phase = animation.tick(phase, true, speed);
            checkTransition(old, phase, speed);
            if (serverPause) {
                serverPause = false;
                phase = animation.synchronize(phase, server, true);
                equal(old, 0F, "one rest tick follows completion");
                equal(phase, 0F, "rest tick phase");
            } else {
                server = (float) (server + speed);
                if (server >= 1F) { server = 0F; serverPause = true; cycles++; }
            }
            equal(phase, server, "client and server cadence");
        }
        check(cycles > 10, "enough completed cycles");
    }
    record Packet(int delivery, float phase, double speed) {}
    static void jitter(double speed) {
        ClientPistonAnimation animation = new ClientPistonAnimation();
        float phase = animation.synchronize(0F, 0F, true);
        float server = 0F;
        double clientSpeed = speed;
        double serverSpeed = speed;
        boolean serverPause = false;
        int cycles = 0, flatTicks = 0, lastDelivery = 0;
        Random random = new Random(3498);
        ArrayDeque<Packet> packets = new ArrayDeque<>();
        for (int tick = 0; tick < 4000; tick++) {
            boolean speedChanged = tick % 73 == 19;
            if (speedChanged) serverSpeed = Math.max(0.01, Math.min(0.16, speed * (random.nextBoolean() ? 0.83 : 1.1)));
            if (serverPause) {
                serverPause = false;
                // Reliable ordered packets, but delivery can occur several client ticks late.
                if (cycles % 17 != 0) {
                    lastDelivery = Math.max(lastDelivery, tick + random.nextInt(6));
                    packets.add(new Packet(lastDelivery, 0F, serverSpeed));
                }
            } else {
                server = (float) (server + serverSpeed);
                if (server >= 1F) { server = 0F; serverPause = true; cycles++; }
            }
            // Mid-stroke speed changes with delayed snapshots.
            if (speedChanged) {
                lastDelivery = Math.max(lastDelivery, tick + random.nextInt(6));
                packets.add(new Packet(lastDelivery, server, serverSpeed));
            }
            while (!packets.isEmpty() && packets.peek().delivery() <= tick) {
                Packet packet = packets.remove();
                float before = phase;
                phase = animation.synchronize(phase, packet.phase(), true);
                equal(phase, before, "packet must not move piston");
                clientSpeed = packet.speed();
            }
            float old = phase;
            phase = animation.tick(phase, true, clientSpeed);
            checkTransition(old, phase, clientSpeed);
            if (old == 0F && phase == 0F) flatTicks++;
            else {
                check(flatTicks <= 1, "extra pause introduced by packet latency");
                flatTicks = 0;
            }
        }
    }
    static void boundaryAndStop() {
        ClientPistonAnimation a = new ClientPistonAnimation();
        float p = a.synchronize(0F, 0.96F, true);
        equal(p, 0.96F, "initial snapshot");
        equal(a.synchronize(p, 0F, true), p, "cycle packet cannot reset returning piston");
        p = a.tick(p, true, 0.08);
        equal(p, 0F, "completed return");
        equal(a.synchronize(p, 0F, true), p, "packet on bottom");
        equal(a.tick(p, true, 0.08), 0F, "single rest tick");
        p = a.tick(0F, true, 0.08);
        check(p > 0F, "next stroke starts without waiting for packet");
        equal(a.synchronize(p, 0F, true), p, "late start packet cannot rewind next stroke");
        p = a.tick(p, true, 0.08);
        check(p > 0.08F, "next stroke keeps advancing");
        equal(a.synchronize(p, 0F, false), p, "stop packet cannot teleport piston");
        for (int i = 0; i < 10; i++) p = a.tick(p, false, 0.08);
        equal(p, 0F, "idle bottom");
        p = a.synchronize(p, 0F, true);
        check(a.tick(p, true, 0.08) > 0F, "restart without extra pause");
        for (float initial : new float[]{0.001F, 0.49F, 0.51F, 0.99F}) {
            a = new ClientPistonAnimation();
            p = a.synchronize(0F, initial, false);
            float previous = height(p);
            for (int i = 0; i < 100; i++) {
                p = a.tick(p, false, 0.01);
                check(height(p) <= previous + 0.000002F, "stopping extended piston");
                previous = height(p);
            }
            equal(p, 0F, "stop clamp");
        }
        a = new ClientPistonAnimation();
        p = a.synchronize(0F, Float.NaN, true);
        equal(p, 0F, "invalid snapshot ignored");
        check(!a.hasSnapshot(), "invalid snapshot not marked initialized");
        check(a.tick(0F, true, Double.NaN) > 0F, "invalid speed fallback");
    }
    public static void main(String[] args) {
        for (double speed : new double[]{0.01, 0.02, 0.04, 0.064, 0.08, 0.16}) {
            steady(speed);
            jitter(speed);
        }
        boundaryAndStop();
        System.out.println("Client piston animation: " + checks + " checks passed");
    }
}
"""


class ClientPistonAnimationTest(unittest.TestCase):
    def test_java_regression(self):
        with tempfile.TemporaryDirectory() as tmp:
            probe = Path(tmp) / 'ClientPistonAnimationProbe.java'
            probe.write_text(PROBE, encoding='utf-8')
            subprocess.run(['javac', '--release', '17', '-d', tmp, str(HELPER), str(probe)], check=True)
            subprocess.run(['java', '-cp', tmp, 'buildcraft.lib.engine.ClientPistonAnimationProbe'], check=True)

    def test_all_engine_layers_use_shared_prediction(self):
        for layer in LAYERS:
            with self.subTest(layer=layer):
                source = (ROOT / layer / ENGINE).read_text(encoding='utf-8')
                self.assertIn('progress = animation.synchronize(progress, serverProgress, isPumping);', source)
                self.assertIn('if (initialSync) lastProgress = progress;', source)
                self.assertIn('progress = clientAnimation().tick(progress, isPumping, pistonSpeed);', source)
                self.assertIn('computeRenderProgress(getProgressClient(partialTicks))', source)
                self.assertNotIn('progress += pistonSpeed;', source)
                # The authoritative midpoint transfer and cycle reset must still exist.
                self.assertIn('if (progress > 0.5 && progressPart == 1)', source)
                self.assertIn('progressPart = 2;', source)
                self.assertIn('progressPart = 0;', source)


if __name__ == '__main__':
    unittest.main()
