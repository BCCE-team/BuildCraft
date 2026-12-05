package buildcraft.builders.tile;

/** Server game-time deadline; independent of viewers and chunk load/unload. */
public final class FillerRefreshCooldown {
    public static final int COOLDOWN_TICKS = 15 * 20;
    private long readyAt;

    public int remainingSeconds(long gameTime) {
        if (gameTime >= readyAt) return 0;
        long remaining = Math.min((long) COOLDOWN_TICKS, readyAt - gameTime);
        return (int) ((remaining + 19L) / 20L);
    }

    public boolean tryStart(long gameTime) {
        if (gameTime < readyAt) return false;
        readyAt = gameTime + COOLDOWN_TICKS;
        return true;
    }

    public long deadline() {
        return readyAt;
    }

    public void restore(long deadline) {
        readyAt = Math.max(0L, deadline);
    }
}
