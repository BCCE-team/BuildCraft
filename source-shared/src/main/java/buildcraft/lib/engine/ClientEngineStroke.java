/*
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0.
 */
package buildcraft.lib.engine;

/** Standalone visual BC8 piston cycle for motors whose power timing comes from another system. */
public final class ClientEngineStroke {
    private final ClientPistonAnimation animation = new ClientPistonAnimation();
    private double lastMovingSpeed = 0.01;
    private float previousPhase;
    private float phase;

    /** A zero rate commands the native return-to-bottom motion rather than freezing mid-stroke. */
    public void tick(float cyclesPerTick) {
        boolean pumping = Float.isFinite(cyclesPerTick) && cyclesPerTick > 0;
        if (pumping) lastMovingSpeed = cyclesPerTick;
        previousPhase = phase;
        phase = animation.tick(phase, pumping, lastMovingSpeed);
    }

    /** Unscaled displacement in blocks, in the same range as the stock BC8 renderer. */
    public float offset(float partialTick) {
        float partial = Float.isFinite(partialTick) ? Math.max(0, Math.min(1, partialTick)) : 0;
        float next = phase;
        if (previousPhase > 0.5F && next < 0.5F) next += 1;
        float progress = (previousPhase * (1 - partial) + next * partial) % 1;
        return Math.min(progress, 1 - progress) * ((16 - 0.01F) / 16F);
    }
}
