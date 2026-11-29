/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0.
 */
package buildcraft.lib.logic.distribution;

import java.math.BigInteger;

/**
 * Overflow-safe sequential proportional allocation.
 *
 * <p>The caller adds every eligible demand first, then visits the same entries in allocation order. Each call removes
 * that entry's weighted demand from the denominator even if the receiver later rejects the offered amount. This mirrors
 * BuildCraft's pipe allocation semantics while keeping the arithmetic independent of Minecraft and loader APIs.</p>
 */
public final class WeightedAllocation {
    // Built-in pipe demands and weights fit in a long. Keep exact arithmetic for large addon values.
    private long remaining;
    private BigInteger largeRemaining;

    public void add(long demand, long weight) {
        if (demand <= 0 || weight <= 0) return;
        if (largeRemaining == null && demand <= Long.MAX_VALUE / weight) {
            long term = demand * weight;
            if (remaining <= Long.MAX_VALUE - term) {
                remaining += term;
                return;
            }
        }
        largeRemaining = remainingAsBigInteger().add(weighted(demand, weight));
    }

    public boolean hasDemand() {
        return largeRemaining == null ? remaining > 0 : largeRemaining.signum() > 0;
    }

    public long offer(long available, long demand, long weight) {
        if (available <= 0 || demand <= 0 || weight <= 0 || !hasDemand()) return 0;
        long offered;
        if (largeRemaining == null && demand <= Long.MAX_VALUE / weight) {
            long term = demand * weight;
            if (term == remaining) {
                offered = available;
            } else if (available <= Long.MAX_VALUE / term) {
                offered = available * term / remaining;
            } else {
                offered = BigInteger.valueOf(available).multiply(BigInteger.valueOf(term))
                    .divide(BigInteger.valueOf(remaining)).longValue();
            }
            remaining -= term;
        } else {
            BigInteger term = weighted(demand, weight);
            BigInteger denominator = remainingAsBigInteger();
            offered = BigInteger.valueOf(available).multiply(term).divide(denominator).longValue();
            largeRemaining = denominator.subtract(term);
        }
        if (offered <= 0) return 0;
        return Math.min(available, offered);
    }

    public int offerInt(int available, long demand, long weight) {
        return (int) offer(Math.max(0, available), demand, weight);
    }

    private BigInteger remainingAsBigInteger() {
        return largeRemaining == null ? BigInteger.valueOf(remaining) : largeRemaining;
    }

    private static BigInteger weighted(long demand, long weight) {
        return BigInteger.valueOf(demand).multiply(BigInteger.valueOf(weight));
    }
}
