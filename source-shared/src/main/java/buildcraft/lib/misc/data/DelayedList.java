/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */

package buildcraft.lib.misc.data;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.RandomAccess;
import java.util.function.Supplier;


/** Implements a delayed list of something- stuff that can be postponed for later retrieval. A specialised ordered queue
 * really. */
public class DelayedList<E> {
    protected final List<List<E>> elements;
    private final Supplier<List<E>> innerListSupplier;

    public DelayedList() {
        this(new RingList<>(), ArrayList::new);
    }

    public static <E> DelayedList<E> createConcurrent() {
        return new DelayedList<E>(
            Collections.synchronizedList(new RingList<>()),
            () -> Collections.synchronizedList(new ArrayList<>())
        ) {
            @Override
            public List<E> advance() {
                synchronized (this.elements) {
                    return super.advance();
                }
            }

            @Override
            public void add(int delay, E element) {
                synchronized (this.elements) {
                    super.add(delay, element);
                }
            }

            @Override
            public void clear() {
                synchronized (this.elements) {
                    super.clear();
                }
            }

            @Override
            public int getMaxDelay() {
                synchronized (this.elements) {
                    return super.getMaxDelay();
                }
            }
        };
    }

    private DelayedList(List<List<E>> actualList, Supplier<List<E>> innerList) {
        elements = actualList;
        innerListSupplier = innerList;
    }

    /** @return The maximum delay value that any of the elements has. */
    public int getMaxDelay() {
        return elements.size();
    }

    /** Advances this list by one, effectively decrementing the delays of every element by one and returning all
     * elements that have a delay of 0.
     * 
     * @return The elements that are no longer on a delay. */
    public List<E> advance() {
        if (elements.isEmpty()) {
            return List.of();
        }
        return elements.remove(0);
    }

    /** Adds an element that will by returned by {@link #advance()} after it has been called delay times.
     * 
     * @param delay The number of times that advance needs to be called for the *next* advance to return this element.
     *            Negative numbers default up to 0. */
    public void add(int delay, E element) {
        if (delay < 0) {
            delay = 0;
        }
        while (elements.size() < delay + 1) {
            elements.add(innerListSupplier.get());
        }
        elements.get(delay).add(element);
    }

    /** @return The inner data structure used to hold the elements. Most useful for saving the elements for later. */
    public List<List<E>> getAllElements() {
        return elements;
    }

    /** Removes *all* elements from this list. */
    public void clear() {
        elements.clear();
    }

    /** Mutable, logically indexed ring: advancing removes the head without shifting all future buckets. */
    private static final class RingList<T> extends AbstractList<T> implements RandomAccess {
        private static final Object[] EMPTY = new Object[0];
        private Object[] data = EMPTY;
        private int head;
        private int size;

        @Override public int size() { return size; }

        private int slot(int index) {
            int tail = data.length - head;
            return index < tail ? head + index : index - tail;
        }

        @SuppressWarnings("unchecked")
        @Override public T get(int index) {
            Objects.checkIndex(index, size);
            return (T) data[slot(index)];
        }

        @Override public T set(int index, T value) {
            T previous = get(index);
            data[slot(index)] = value;
            return previous;
        }

        @Override public void add(int index, T value) {
            if (index < 0 || index > size) throw new IndexOutOfBoundsException(index);
            if (size == data.length) {
                Object[] expanded = new Object[Math.max(4, size + Math.max(1, size / 2))];
                int first = Math.min(size, data.length - head);
                System.arraycopy(data, head, expanded, 0, first);
                System.arraycopy(data, 0, expanded, first, size - first);
                data = expanded;
                head = 0;
            }
            for (int i = size; i > index; i--) data[slot(i)] = data[slot(i - 1)];
            data[slot(index)] = value;
            size++;
            modCount++;
        }

        @Override public T remove(int index) {
            T previous = get(index);
            if (index == 0) {
                data[head] = null;
                head = head + 1 == data.length ? 0 : head + 1;
            } else {
                for (int i = index; i < size - 1; i++) data[slot(i)] = data[slot(i + 1)];
                data[slot(size - 1)] = null;
            }
            if (--size == 0) head = 0;
            modCount++;
            return previous;
        }

        @Override public void clear() {
            Arrays.fill(data, null);
            head = 0;
            size = 0;
            modCount++;
        }
    }
}
