/* Copyright (c) 2026 BCCE contributors. MPL-2.0. */
package buildcraft.lib.client.render.fluid;

/** Vanilla liquid corner smoothing, expressed as depth measured DOWN from the block ceiling. */
final class GasSurfaceGeometry {
    private GasSurfaceGeometry() {}

    static float cornerDepth(float center, float a, float b, float diagonal) {
        if (center >= 1 || a >= 1 || b >= 1) return 1;
        boolean useDiagonal = a > 0 || b > 0;
        if (useDiagonal && diagonal >= 1) return 1;
        float sum = weighted(center) + weighted(a) + weighted(b);
        int weights = weight(center) + weight(a) + weight(b);
        if (useDiagonal) {
            sum += weighted(diagonal);
            weights += weight(diagonal);
        }
        return weights == 0 ? 0 : sum / weights;
    }

    private static int weight(float depth) {
        return depth < 0 ? 0 : depth >= 0.8F ? 10 : 1;
    }

    private static float weighted(float depth) {
        return depth * weight(depth);
    }

    static float surfaceY(float depth) {
        return 1 - depth;
    }
}
