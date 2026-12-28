/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import net.openhft.chronicle.bytes.util.DecoratedBufferUnderflowException;
import net.openhft.chronicle.core.annotation.NonNegative;
import net.openhft.chronicle.core.io.ClosedIllegalStateException;
import net.openhft.chronicle.core.io.ThreadingIllegalStateException;
import org.jetbrains.annotations.NotNull;

import java.nio.BufferUnderflowException;

/**
 * Represents a fixed-size view over a region of another {@link BytesStore}.
 * The view has its own start offset and capacity, effectively creating a slice
 * of the parent store. It is non elastic and extends {@link VanillaBytes}.
 *
 * @param <U> the type of the underlying object
 */
@SuppressWarnings("rawtypes")
public class SubBytes<U> extends VanillaBytes<U> {
    private final long start;
    private final long capacity;

    /**
     * Creates a sub region view of the supplied {@code bytesStore}.
     * The new view spans the absolute offsets {@code start} (inclusive) to
     * {@code capacity} (exclusive) of the parent store. The initial read and write
     * positions are set to {@code start} and the read and write limits to {@code capacity}.
     *
     * @param bytesStore the parent store
     * @param start      absolute start offset within {@code bytesStore}
     * @param capacity   absolute end offset (exclusive) within {@code bytesStore}; this is also the view's capacity
     * @throws BufferUnderflowException       if {@code start} is before {@code bytesStore.start()},
     *                                        {@code capacity} is less than {@code start}, or
     *                                        {@code capacity} exceeds {@code bytesStore.realCapacity()}
     * @throws ClosedIllegalStateException    if the resource has been released or closed
     * @throws ThreadingIllegalStateException if accessed by multiple threads in an unsafe way
     */
    @SuppressWarnings("this-escape")
    public SubBytes(@NotNull BytesStore<?, ?> bytesStore, @NonNegative long start, @NonNegative long capacity)
            throws IllegalStateException, IllegalArgumentException, BufferUnderflowException {
        super(checkRange(bytesStore, start, capacity));
        this.start = start;
        this.capacity = capacity;
        clear();
        readLimit(writeLimit());
    }

    private static BytesStore<?, ?> checkRange(BytesStore<?, ?> bytesStore, long start, long capacity) {
        if (start < bytesStore.start() || capacity < start || capacity > bytesStore.realCapacity())
            throw new DecoratedBufferUnderflowException("SubBytes start: " + start + ", end: " + capacity
                    + " outside store [" + bytesStore.start() + ", " + bytesStore.realCapacity() + "]");
        return bytesStore;
    }

    /**
     * Returns the fixed capacity supplied at construction.
     */
    @NonNegative
    @Override
    public long capacity() {
        return capacity;
    }

    /**
     * Returns the absolute start offset within the parent store.
     */
    @NonNegative
    @Override
    public long start() {
        return start;
    }

    /**
     * Returns the real capacity, which is identical to {@link #capacity()} for this view.
     */
    @NonNegative
    @Override
    public long realCapacity() {
        return capacity;
    }
}
