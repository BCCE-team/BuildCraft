package buildcraft.transport.api2;

/** Transient demand for a non-physical energy link. Offers expire after one
 * more tick, so unloaded, disabled and disconnected endpoints cannot keep
 * their upstream provider active. Multiple receivers share a bounded budget. */
public final class RemotePowerDemand {
    private long tick = Long.MIN_VALUE;
    private long current;
    private long previous;

    public void offer(long now, long amount, long capacity) {
        if (amount <= 0 || capacity <= 0) return;
        if (tick != now) {
            previous = tick != Long.MIN_VALUE && now - tick == 1 ? current : 0;
            current = 0;
            tick = now;
        }
        long bounded = Math.min(capacity, current);
        current = bounded + Math.min(capacity - bounded, amount);
    }

    public long get(long now) {
        if (tick == now) return Math.max(current, previous);
        if (tick != Long.MIN_VALUE && now - tick == 1) return current;
        return 0;
    }
}
