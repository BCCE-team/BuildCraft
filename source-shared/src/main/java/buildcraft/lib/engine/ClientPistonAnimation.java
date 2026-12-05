/*
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0.
 */
package buildcraft.lib.engine;

/** Client-side prediction of the BC8 piston cycle; never drives energy transfer. */
final class ClientPistonAnimation {
    private static final double MAX_CORRECTION_FRACTION = 0.125;
    private boolean hasSnapshot;
    private boolean bottomPause;
    private double phaseError;

    boolean hasSnapshot() {
        return hasSnapshot;
    }

    float synchronize(float phase, float serverPhase, boolean pumping) {
        if (!Float.isFinite(serverPhase)) return phase;
        serverPhase = Math.max(0F, Math.min(1F, serverPhase));
        if (serverPhase == 1F) serverPhase = 0F;
        if (!hasSnapshot) {
            hasSnapshot = true;
            bottomPause = false;
            phaseError = 0;
            return serverPhase;
        }
        if (pumping) {
            // Compare phases on a circle. A start-of-stroke packet must never rewind a visible stroke.
            phaseError = (double) serverPhase - phase;
            if (phaseError > 0.5) phaseError -= 1;
            else if (phaseError < -0.5) phaseError += 1;
        } else {
            phaseError = 0;
            bottomPause = false;
        }
        return phase;
    }

    float tick(float phase, boolean pumping, double speed) {
        if (!Float.isFinite(phase) || phase < 0F || phase >= 1F) phase = 0F;
        // The native heat-derived speed is normally 0.01..0.16. Bound invalid snapshots/fallbacks.
        if (!Double.isFinite(speed) || speed <= 0) speed = 0.01;
        speed = Math.min(speed, 0.25);
        if (!pumping) {
            bottomPause = false;
            phaseError = 0;
            // Return to the nearest bottom without crossing the top or overshooting zero.
            if (phase > 0.5F) {
                float next = (float) (phase + speed);
                return next >= 1F ? 0F : next;
            }
            return Math.max(0F, (float) (phase - speed));
        }
        if (bottomPause) {
            // The server spends one tick starting the next stroke without advancing its phase.
            bottomPause = false;
            return 0F;
        }
        // A one-tick deadband absorbs ordinary packet timing jitter. Larger phase errors are
        // corrected only through the speed, so neither the inbound nor outbound stroke reverses.
        double correction = Math.copySign(Math.min(Math.max(0, Math.abs(phaseError) - speed),
            speed * MAX_CORRECTION_FRACTION), phaseError);
        phaseError -= correction;
        float next = (float) (phase + speed + correction);
        if (next >= 1F) {
            bottomPause = true;
            return 0F;
        }
        return next;
    }
}
