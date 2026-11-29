/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */

package buildcraft.lib.misc.data;

public class AverageInt {
    private final int[] data;
    private final int precise;
    private int pos;
    private int averageRaw, tickValue;
    private int nonZeroSamples;

    public AverageInt(int precise) {
        this.precise = precise;
        this.data = new int[precise];
    }

    public void clear() {
        if (nonZeroSamples != 0) java.util.Arrays.fill(data, 0);
        this.pos = 0;
        this.averageRaw = 0;
        this.tickValue = 0;
        this.nonZeroSamples = 0;
    }

    public double getAverage() {
        return (double) averageRaw / precise;
    }

    /** True only when both the rolling window and the pending sample contain no data. */
    public boolean isEmpty() {
        return nonZeroSamples == 0 && tickValue == 0;
    }

    public void tick(int value) {
        internalTick(tickValue + value);
        tickValue = 0;
    }

    public void tick() {
        internalTick(tickValue);
        tickValue = 0;
    }

    private void internalTick(int value) {
        if (precise == 0) throw new ArithmeticException("/ by zero");
        if (++pos == precise) pos = 0;
        int oldValue = data[pos];
        data[pos] = value;
        if (oldValue == 0 && value != 0) {
            nonZeroSamples++;
        } else if (oldValue != 0 && value == 0) {
            nonZeroSamples--;
        }
        // Integer addition/subtraction has the same wraparound as a full int sum.
        // Every replacement maintains the invariant, including when the ring wraps.
        averageRaw = averageRaw - oldValue + value;
    }

    public void push(int value) {
        tickValue += value;
    }
}
