/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes.ref;

import net.openhft.chronicle.bytes.Bytes;
import net.openhft.chronicle.bytes.BytesStore;
import net.openhft.chronicle.core.Jvm;
import net.openhft.chronicle.core.OS;
import net.openhft.chronicle.core.annotation.NonNegative;
import net.openhft.chronicle.core.io.ClosedIllegalStateException;
import net.openhft.chronicle.core.io.ThreadingIllegalStateException;
import net.openhft.chronicle.core.values.IntValue;
import org.jetbrains.annotations.NotNull;

import java.nio.BufferOverflowException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static java.nio.charset.StandardCharsets.ISO_8859_1;

/**
 * Fixed-width text array of 32-bit integers for diagnostics.
 * <p>The bytes encode {@code capacity}, {@code used} and zero-padded values.
 * Locking relies on the {@code locked} flag in each entry.</p>
 *
 * <p> Magic constants such as {@code FALSE} and {@code TRUE} hold the
 * lock state.
 * <p> Debugging aid; not for high-performance operations.
 * <p>Count updates accept values from zero through the bound capacity and throw
 * {@link IllegalArgumentException} outside that range. A bound reference reports
 * the stored count, including counts written by older applications.</p>
 */
@SuppressWarnings("rawtypes")
public class TextIntArrayReference extends AbstractReference implements ByteableIntArrayValues {
    private static final byte[] SECTION1 = "{ locked: false, capacity: ".getBytes(ISO_8859_1);
    private static final byte[] SECTION2 = ", used: ".getBytes(ISO_8859_1);
    private static final byte[] SECTION3 = ", values: [ ".getBytes(ISO_8859_1);
    private static final byte[] SECTION4 = " ] }\n".getBytes(ISO_8859_1);
    private static final byte[] ZERO = "0000000000".getBytes(ISO_8859_1);
    private static final byte[] SEP = ", ".getBytes(ISO_8859_1);

    private static final int DIGITS = ZERO.length;
    private static final int CAPACITY = SECTION1.length;
    private static final int USED = CAPACITY + DIGITS + SECTION2.length;
    private static final int VALUES = USED + DIGITS + SECTION3.length;
    private static final int VALUE_SIZE = DIGITS + SEP.length;
    private static final int LOCK_OFFSET = 10;
    private static final int[] UNLOCKED_WORD = {
            nativeWord('f', 'a', 'l', 's'),
            nativeWord(' ', 'f', 'a', 'l'),
            nativeWord(':', ' ', 'f', 'a'),
            nativeWord('d', ':', ' ', 'f')
    };
    private static final int[] LOCKED_WORD = {
            nativeWord(' ', 't', 'r', 'u'),
            nativeWord(' ', ' ', 't', 'r'),
            nativeWord(':', ' ', ' ', 't'),
            nativeWord('d', ':', ' ', ' ')
    };

    private static int nativeWord(char c0, char c1, char c2, char c3) {
        return ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN
                ? (c0 | (c1 << 8) | (c2 << 16) | (c3 << 24))
                : ((c0 << 24) | (c1 << 16) | (c2 << 8) | c3);
    }

    private long length = VALUES;

    /**
     * Writes an array of integers to the specified {@link Bytes} instance in a text format.
     *
     * @param bytes    the Bytes instance to write to.
     * @param capacity the capacity of the array to be written.
     * @throws BufferOverflowException If there's not enough space in the buffer to write the array.
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    public static void write(@NotNull Bytes<?> bytes, @NonNegative long capacity)
            throws IllegalStateException, BufferOverflowException {
        long start = bytes.writePosition();
        bytes.write(SECTION1);
        bytes.append(capacity);
        while (bytes.writePosition() - start < CAPACITY + DIGITS) {
            bytes.writeUnsignedByte(' ');
        }
        bytes.write(SECTION2);
        bytes.write(ZERO);
        bytes.write(SECTION3);
        for (long i = 0; i < capacity; i++) {
            if (i > 0) {
                bytes.appendUtf8(", ");
            }
            bytes.write(ZERO);
        }
        bytes.write(SECTION4);
    }

    /**
     * Determines the length of the array in the text format represented in the given {@link BytesStore}.
     *
     * @param bytes  the BytesStore containing the text representation.
     * @param offset the offset at which the text representation starts.
     * @return the length of the array in text format.
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    public static long peakLength(@NotNull BytesStore<?, ?> bytes, @NonNegative long offset)
            throws IllegalStateException {
        long capacity = bytes.parseLong(offset + CAPACITY);
        return capacity * VALUE_SIZE - (capacity > 0 ? SEP.length : 0)
                + VALUES + SECTION4.length;
    }

    @Override
    public long getUsed()
            throws IllegalStateException {
        try {
            return bytesStore.parseLong(USED + offset);
        } catch (NullPointerException e) {
            throwExceptionIfClosed();
            throw e;
        }
    }

    private void setUsed(long used)
            throws IllegalStateException, IllegalArgumentException {
        try {
            bytesStore.append(USED + offset, used, DIGITS);
        } catch (NullPointerException e) {
            throwExceptionIfClosed();
            throw e;
        }
    }

    private int lockMisalignment(long lockPos) {
        if (bytesStore.isDirectMemory())
            return (int) (bytesStore.addressForRead(lockPos) & 3);
        Object underlying = bytesStore.underlyingObject();
        int base = Jvm.arrayByteBaseOffset();
        if (underlying instanceof ByteBuffer)
            base += ((ByteBuffer) underlying).arrayOffset();
        return (int) ((base + lockPos) & 3);
    }

    private boolean tryLock() {
        long lockPos = LOCK_OFFSET + offset;
        int shift = Jvm.isArm() ? lockMisalignment(lockPos) : 0;
        if (!bytesStore.compareAndSwapInt(lockPos - shift, UNLOCKED_WORD[shift], LOCKED_WORD[shift]))
            return false;
        if (shift >= 3)
            bytesStore.writeByte(offset + 11, (byte) 't');
        if (shift >= 2)
            bytesStore.writeByte(offset + 12, (byte) 'r');
        if (shift >= 1)
            bytesStore.writeByte(offset + 13, (byte) 'u');
        return true;
    }

    private void unlock() {
        long lockPos = LOCK_OFFSET + offset;
        int shift = Jvm.isArm() ? lockMisalignment(lockPos) : 0;
        if (shift >= 3)
            bytesStore.writeByte(offset + 11, (byte) 'a');
        if (shift >= 2)
            bytesStore.writeByte(offset + 12, (byte) 'l');
        if (shift >= 1)
            bytesStore.writeByte(offset + 13, (byte) 's');
        bytesStore.writeOrderedInt(lockPos - shift, UNLOCKED_WORD[shift]);
    }

    /**
     * Raises the {@code used} metadata field to {@code usedAtLeast} without modifying array elements;
     * smaller values leave it unchanged.
     */
    @Override
    public void setMaxUsed(long usedAtLeast)
            throws IllegalStateException {
        if (bytesStore != null)
            checkUsedForWrite(usedAtLeast, getCapacity());
        try {
            while (true) {
                if (!tryLock())
                    continue;
                try {
                    if (getUsed() < usedAtLeast) {
                        setUsed(usedAtLeast);
                    }
                    break;
                } finally {
                    unlock();
                }
            }
        } catch (NullPointerException e) {
            throwExceptionIfClosed();
            throw e;
        }
    }

    @Override
    public long getCapacity() {
        return (length - VALUES) / VALUE_SIZE;
    }

    @Override
    public ByteableIntArrayValues capacity(@NonNegative long arrayLength) {
        BytesStore<?, ?> bytesStore = bytesStore();
        long len = sizeInBytes(arrayLength);
        if (bytesStore == null) {
            this.length = len;
        } else {
            assert this.length == len;
        }
        return this;
    }

    /**
     * Checks that {@code index} lies within {@code [0, getCapacity())} when this reference is bound.
     * An unbound or closed reference is left to fail on the store access as before.
     *
     * @param index the element index to check
     * @throws IndexOutOfBoundsException if the reference is bound and {@code index} is outside the array
     */
    private void checkIndex(long index) {
        if (bytesStore != null) {
            long capacity = getCapacity();
            if (index < 0 || index >= capacity)
                throw new IndexOutOfBoundsException("index " + index + " not in [0, " + capacity + ")");
        }
    }

    @Override
    public int getValueAt(@NonNegative long index)
            throws IllegalStateException {
        try {
            checkIndex(index);
            return (int) bytesStore.parseLong(VALUES + offset + index * VALUE_SIZE);
        } catch (NullPointerException e) {
            throwExceptionIfClosed();
            throw e;
        }
    }

    @Override
    public void setValueAt(@NonNegative long index, int value)
            throws IllegalStateException {
        try {
            checkIndex(index);
            bytesStore.append(VALUES + offset + index * VALUE_SIZE, value, DIGITS);
        } catch (NullPointerException e) {
            throwExceptionIfClosed();
            throw e;
        }
    }

    @Override
    public void bindValueAt(@NonNegative long index, IntValue value) {
        throw new UnsupportedOperationException("todo");
    }

    @Override
    public int getVolatileValueAt(@NonNegative long index)
            throws IllegalStateException {
        OS.memory().loadFence();
        return getValueAt(index);
    }

    @Override
    public void setOrderedValueAt(@NonNegative long index, int value)
            throws IllegalStateException {
        setValueAt(index, value);
        OS.memory().storeFence();
    }

    @Override
    public boolean compareAndSet(@NonNegative long index, int expected, int value)
            throws IllegalStateException {
        try {
            if (!tryLock())
                return false;
            boolean ret = false;
            try {
                if (getVolatileValueAt(index) == expected) {
                    setOrderedValueAt(index, value);
                    ret = true;
                }
                return ret;
            } finally {
                unlock();
            }
        } catch (NullPointerException e) {
            throwExceptionIfClosed();
            throw e;
        }
    }

    @Override
    public void bytesStore(final @NotNull BytesStore bytes, @NonNegative long offset, @NonNegative long length)
            throws IllegalStateException, IllegalArgumentException, BufferOverflowException {
        throwExceptionIfClosedInSetter();

        long peakLength = peakLength(bytes, offset);
        // Earlier readers reported an empty record two separator bytes short.
        boolean legacyEmpty = peakLength == VALUES + SECTION4.length && length == peakLength - SEP.length;
        if (length != peakLength && !legacyEmpty)
            throw new IllegalArgumentException(length + " != " + peakLength);
        super.bytesStore(bytes, offset, length);
        this.length = length;
    }

    @Override
    public boolean isNull() {
        return bytesStore == null;
    }

    /**
     * Releases the backing-store reservation and clears this binding without closing the reference,
     * so it can be rebound.
     */
    @Override
    public void reset()
            throws IllegalStateException {
        throwExceptionIfClosedInSetter();

        releaseBytesStore();
        offset = 0;
        length = 0;
    }

    @Override
    public long maxSize() {
        return length;
    }

    /**
     * Returns a String representation of this TextIntArrayReference.
     *
     * @return A String representation.
     */
    @NotNull
    @Override
    public String toString() {
        if (bytesStore == null) {
            return "LongArrayTextReference{" +
                    "bytes=null" +
                    ", offset=" + offset +
                    ", length=" + length +
                    '}';
        }

        try {
            return "value: " + getValueAt(0) + " ...";
        } catch (Exception e) {
            return e.toString();
        }
    }

    /**
     * Calculates the size in bytes needed for storing an array with the specified capacity.
     *
     * @param capacity The capacity of the array.
     * @return The size in bytes needed to store the array.
     */
    @Override
    public long sizeInBytes(@NonNegative long capacity) {
        return capacity * VALUE_SIZE + VALUES + SECTION4.length
                - (capacity > 0 ? SEP.length : 0);
    }
}
