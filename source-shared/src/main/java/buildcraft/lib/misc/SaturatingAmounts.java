package buildcraft.lib.misc;

/** Non-negative resource counts used by builders and quarries. */
public final class SaturatingAmounts {
    private SaturatingAmounts() { }

    public static long saturatingAdd(long left, long right) {
        if (right <= 0) return Math.max(0, left);
        if (left >= Long.MAX_VALUE - right) return Long.MAX_VALUE;
        return Math.max(0, left) + right;
    }
}
