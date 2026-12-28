/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import net.openhft.chronicle.bytes.internal.BytesInternal;
import net.openhft.chronicle.bytes.util.DecoratedBufferUnderflowException;
import net.openhft.chronicle.core.Maths;
import net.openhft.chronicle.core.UnsafeMemory;
import net.openhft.chronicle.core.annotation.NonNegative;
import net.openhft.chronicle.core.io.ClosedIllegalStateException;
import net.openhft.chronicle.core.io.IORuntimeException;
import net.openhft.chronicle.core.io.ThreadingIllegalStateException;
import net.openhft.chronicle.core.util.Histogram;
import net.openhft.chronicle.core.util.ThrowingConsumer;
import net.openhft.chronicle.core.util.ThrowingConsumerNonCapturing;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.BufferOverflowException;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;

import static net.openhft.chronicle.bytes.internal.ReferenceCountedUtil.throwExceptionIfReleased;
import static net.openhft.chronicle.core.UnsafeMemory.MEMORY;
import static net.openhft.chronicle.core.util.ObjectUtils.requireNonNull;

/**
 * Provides sequential, cursor based reading of binary and textual data from a
 * stream or buffer. Methods advance the {@link #readPosition()} by the number
 * of bytes consumed and can interleave bulk reads with text parsing helpers.
 * Implementations may also offer lenient mode in which reads beyond a limit
 * return defaults instead of throwing, which is useful when peeking at headers
 * on potentially truncated buffers.
 *
 * @param <S> the concrete type
 */
@SuppressWarnings({"rawtypes", "unchecked"})
public interface StreamingDataInput<S extends StreamingDataInput<S>> extends StreamingCommon<S> {

    /**
     * Sets the read position of this StreamingDataInput.
     *
     * @param position the new read position, must be non-negative
     * @return this StreamingDataInput instance, for chaining
     * @throws BufferUnderflowException       If the new position is greater than the limit
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    @NotNull
    S readPosition(@NonNegative long position)
            throws BufferUnderflowException, IllegalStateException, ClosedIllegalStateException, ThreadingIllegalStateException;

    /**
     * Sets the read position after first widening the read limit to
     * {@link #capacity()}. Useful when random access is required regardless of
     * the current limit.
     *
     * @param position the new read position
     * @return this instance for chaining
     * @throws BufferUnderflowException       if the position is beyond the capacity
     * @throws ClosedIllegalStateException    if the resource has been released or closed
     * @throws ThreadingIllegalStateException if accessed by multiple threads in an unsafe way
     */
    @NotNull
    default S readPositionUnlimited(@NonNegative long position)
            throws BufferUnderflowException, ClosedIllegalStateException, ThreadingIllegalStateException {
        return readLimitToCapacity().readPosition(position);
    }

    /**
     * Sets the read position and limit of this StreamingDataInput based on the specified position and remaining values.
     *
     * @param position  the new read position, must be non-negative
     * @param remaining the non-negative number of bytes in the window
     * @return this StreamingDataInput instance, for chaining
     * @throws BufferUnderflowException       If the new position is greater than the read limit
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    @NotNull
    default S readPositionRemaining(@NonNegative long position, @NonNegative long remaining)
            throws BufferUnderflowException, ClosedIllegalStateException, ThreadingIllegalStateException {
        long limit = BytesInternal.checkedReadLimit(start(), position, remaining);
        if (limit < readPosition())
            return readPosition(position).readLimit(limit);
        readLimit(limit);
        return readPosition(position);
    }

    /**
     * Sets the read limit of this StreamingDataInput.
     *
     * Checked Bytes reject a limit below the current read position and preserve both cursors.
     *
     * @param limit the new read limit, must be non-negative
     * @return this StreamingDataInput instance, for chaining
     * @throws BufferUnderflowException       If the new limit is less than the read position
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    @NotNull
    S readLimit(@NonNegative long limit)
            throws BufferUnderflowException, ThreadingIllegalStateException;

    /**
     * Sets the read limit of this StreamingDataInput to its capacity.
     *
     * @return this StreamingDataInput instance, for chaining
     * @throws BufferUnderflowException       If the capacity is less than the read position
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    default S readLimitToCapacity()
            throws BufferUnderflowException, ThreadingIllegalStateException {
        return readLimit(capacity());
    }

    /**
     * Advances the read position by {@code bytesToSkip}. If
     * {@linkplain #lenient() lenient mode} is active, attempts to move beyond
     * the read limit are capped at the limit without throwing.
     *
     * @param bytesToSkip the number of bytes to skip
     * @return this instance for chaining
     * @throws BufferUnderflowException       if the new position exceeds the limit and lenient mode is off
     * @throws ClosedIllegalStateException    if the resource has been released or closed
     * @throws ThreadingIllegalStateException if accessed by multiple threads in an unsafe way
     */
    @NotNull
    S readSkip(long bytesToSkip)
            throws BufferUnderflowException, IllegalStateException, ClosedIllegalStateException, ThreadingIllegalStateException;

    /**
     * Obtains the current read position, optionally skipping padding bytes if specified.
     * Useful when reading data with headers that may include padding.
     *
     * @param skipPadding if true, aligns the read position to a 4-byte boundary by skipping padding bytes
     * @return the current read position
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    default long readPositionForHeader(boolean skipPadding) throws ClosedIllegalStateException, ThreadingIllegalStateException {
        long position = readPosition();
        if (skipPadding)
            return readSkip(BytesUtil.padOffset(position)).readPosition();
        return position;
    }

    /**
     * Unchecked version of readSkip(1). This method skips one byte without performing any limit checks.
     * Use this method only when you are certain that it is safe to do so, and you have identified a performance issue with readSkip(1).
     */
    void uncheckedReadSkipOne();

    /**
     * Unchecked version of readSkip(-1). This method skips back one byte without performing any limit checks.
     * Use this method only when you are certain that it is safe to do so, and you have identified a performance issue with readSkip(-1).
     */
    void uncheckedReadSkipBackOne();

    /**
     * Temporarily restricts the {@link #readLimit()} to {@code readPosition() + length},
     * invokes {@code bytesConsumer}, then restores the original limit and
     * advances the read position by {@code length}. Intended for processing
     * length prefixed sections.
     *
     * @param length        the temporary length
     * @param bytesConsumer action to perform within the bounds
     * @param sb            optional string builder used by some consumers
     * @param toBytes       optional buffer used by some consumers
     * @throws BufferUnderflowException       if the length exceeds the remaining bytes
     * @throws IORuntimeException             if the consumer throws an I/O error
     * @throws ClosedIllegalStateException    if the resource has been released or closed
     * @throws ThreadingIllegalStateException if accessed by multiple threads in an unsafe way
     */
    default void readWithLength0(@NonNegative long length, @NotNull ThrowingConsumerNonCapturing<S, IORuntimeException, BytesOut> bytesConsumer, StringBuilder sb, BytesOut<?> toBytes)
            throws BufferUnderflowException, IORuntimeException, ClosedIllegalStateException, ThreadingIllegalStateException {
        requireNonNull(bytesConsumer);
        if (length > readRemaining())
            throw new BufferUnderflowException();
        long limit0 = readLimit();
        long limit = readPosition() + length;
        try {
            readLimit(limit);
            bytesConsumer.accept((S) this, sb, toBytes);
        } finally {
            readLimit(limit0);
            readPosition(limit);
        }
    }

    /**
     * Same as {@link #readWithLength0(long, ThrowingConsumerNonCapturing, StringBuilder, BytesOut)}
     * but without the extra {@code StringBuilder} and {@code BytesOut}
     * parameters.
     *
     * @param length        the temporary length
     * @param bytesConsumer action to perform within the bounds
     * @throws BufferUnderflowException       if the length exceeds the remaining bytes
     * @throws IORuntimeException             if the consumer throws an I/O error
     * @throws ClosedIllegalStateException    if the resource has been released or closed
     * @throws ThreadingIllegalStateException if accessed by multiple threads in an unsafe way
     */
    default void readWithLength(@NonNegative long length, @NotNull ThrowingConsumer<S, IORuntimeException> bytesConsumer)
            throws BufferUnderflowException, IORuntimeException, ClosedIllegalStateException, ThreadingIllegalStateException {
        requireNonNull(bytesConsumer);
        if (length > readRemaining())
            throw new BufferUnderflowException();
        long limit0 = readLimit();
        long limit = readPosition() + length;
        try {
            readLimit(limit);
            bytesConsumer.accept((S) this);
        } finally {
            readLimit(limit0);
            readPosition(limit);
        }
    }

    /**
     * Provides an InputStream for the data represented by this StreamingDataInput.
     *
     * @return an InputStream over the underlying data
     */
    @NotNull
    default InputStream inputStream() {
        return new StreamingInputStream(this);
    }

    /**
     * Reads a variable-length integer encoded using the stop-bit encoding.
     * This method is equivalent to calling {@code BytesInternal.readStopBit(this)}.
     *
     * @return the decoded integer
     * @throws IORuntimeException             If an I/O error occurs
     * @throws BufferUnderflowException       If there's not enough data to read
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    default long readStopBit()
            throws IORuntimeException, ClosedIllegalStateException, BufferUnderflowException {
        return BytesInternal.readStopBit(this);
    }

    /**
     * Reads a variable-length character encoded using the stop-bit encoding.
     * Accepts unsigned values through 65535 and signed 16-bit values written as two's complement.
     *
     * @return the decoded character
     * @throws IORuntimeException             If an I/O error occurs, or the decoded value does not fit in a char
     * @throws BufferUnderflowException       If there's not enough data to read
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    default char readStopBitChar()
            throws IORuntimeException, ClosedIllegalStateException, BufferUnderflowException {
        return BytesInternal.readStopBitChar(this);
    }

    /**
     * Reads a variable-length double encoded using the stop-bit encoding.
     * A continuation on the tenth byte raises an exception before the next byte is read.
     *
     * @return the decoded double
     * @throws IORuntimeException             If the encoding is longer than the 10 bytes a double can need
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    default double readStopBitDouble()
            throws IORuntimeException, ClosedIllegalStateException {
        return BytesInternal.readStopBitDouble(this);
    }

    /**
     * Reads the packed decimal representation written by
     * {@link StreamingDataOutput#writeStopBitDecimal(double)}.
     * The unscaled value and decimal scale are packed into a single
     * stop-bit encoded integer.
     *
     * @return the decoded decimal number
     * @throws BufferUnderflowException       If there's not enough data to read
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    default double readStopBitDecimal()
            throws ClosedIllegalStateException, BufferUnderflowException {
        long value = readStopBit();
        // value % 10 is in -9..9, so this cannot overflow even for Long.MIN_VALUE
        int scale = (int) Math.abs(value % 10);
        value /= 10;
        return (double) value / Maths.tens(scale);
    }

    /**
     * Reads a boolean value from the input stream.
     * It reads a byte and converts it into a boolean using {@code BytesUtil.byteToBoolean(b)}.
     *
     * @return the boolean value
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    default boolean readBoolean()
            throws ClosedIllegalStateException, ThreadingIllegalStateException {
        byte b = readByte();
        return BytesUtil.byteToBoolean(b);
    }

    /**
     * Reads a byte value from the input stream.
     *
     * @return the byte value
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    byte readByte()
            throws ClosedIllegalStateException, ThreadingIllegalStateException;

    /**
     * Reads a raw byte value from the input stream.
     * The main difference between this method and {@code readByte()} is that the latter might perform additional processing or checks.
     *
     * @return the raw byte value
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    default byte rawReadByte()
            throws ClosedIllegalStateException, ThreadingIllegalStateException {
        return readByte();
    }

    /**
     * Reads a character value from the input stream.
     * The character is read using the stop-bit encoding.
     *
     * @return the character value
     * @throws ClosedIllegalStateException If the resource has been released or closed.
     * @throws BufferUnderflowException    If there's not enough data to read
     */
    default char readChar()
            throws ClosedIllegalStateException, BufferUnderflowException {
        return readStopBitChar();
    }

    /**
     * Reads the next unsigned 8-bit value from the input stream.
     * If there is no byte available, it returns -1.
     *
     * @return the next unsigned 8-bit value or -1
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    int readUnsignedByte()
            throws ClosedIllegalStateException, ThreadingIllegalStateException;

    /**
     * Reads the next unsigned 8-bit value from the input stream without performing boundary checks.
     * If there is no byte available, it returns -1. Use this method with caution as it bypasses checks for data availability.
     *
     * @return the next unsigned 8-bit value or -1
     */
    int uncheckedReadUnsignedByte();

    /**
     * Reads a 16-bit short value from the input stream.
     *
     * @return the 16-bit short value
     * @throws BufferUnderflowException       If there's not enough data to read
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    short readShort()
            throws BufferUnderflowException, IllegalStateException, ClosedIllegalStateException, ThreadingIllegalStateException;

    /**
     * Reads a 16-bit value from the input stream and converts it to an unsigned short by masking the sign bit.
     *
     * @return the unsigned 16-bit value
     * @throws BufferUnderflowException       If there's not enough data to read
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    default int readUnsignedShort()
            throws BufferUnderflowException, ClosedIllegalStateException, ThreadingIllegalStateException {
        return readShort() & 0xFFFF;
    }

    /**
     * Reads a 24-bit signed integer value from the input stream.
     * This is achieved by reading an unsigned short and an unsigned byte, and then
     * bit-shifting and combining them to form a 24-bit integer.
     *
     * @return the 24-bit integer value
     * @throws BufferUnderflowException       If there's not enough data to read
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    default int readInt24()
            throws BufferUnderflowException, ClosedIllegalStateException, ThreadingIllegalStateException {
        return readUnsignedShort() | (readUnsignedByte() << 24 >> 8);
    }

    /**
     * Reads a 24-bit unsigned integer value from the input stream.
     * This is achieved by reading an unsigned short and an unsigned byte, and then
     * bit-shifting and combining them to form a 24-bit unsigned integer.
     *
     * @return the 24-bit unsigned integer value
     * @throws BufferUnderflowException       If there's not enough data to read
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    default int readUnsignedInt24()
            throws BufferUnderflowException, ClosedIllegalStateException, ThreadingIllegalStateException {
        return readUnsignedShort() | (readUnsignedByte() << 16);
    }

    /**
     * Reads a 32-bit integer value from the input stream.
     *
     * @return the 32-bit integer value
     * @throws BufferUnderflowException       If there's not enough data to read
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    int readInt()
            throws BufferUnderflowException, ClosedIllegalStateException, ThreadingIllegalStateException;

    /**
     * Reads a 32-bit integer value from the input stream without performing boundary checks.
     * Use this method with caution as it bypasses checks for data availability.
     *
     * @return the 32-bit integer value
     * @throws BufferUnderflowException       If there's not enough data to read
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    default int rawReadInt()
            throws BufferUnderflowException, ClosedIllegalStateException, ThreadingIllegalStateException {
        return readInt();
    }

    /**
     * Reads a 32-bit value from the input stream and converts it to an unsigned integer by masking the sign bit.
     *
     * @return the unsigned 32-bit integer value
     * @throws BufferUnderflowException       If there's not enough data to read
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    default long readUnsignedInt()
            throws BufferUnderflowException, ClosedIllegalStateException, ThreadingIllegalStateException {
        return readInt() & 0xFFFFFFFFL;
    }

    /**
     * Reads a 64-bit long value from the input stream.
     *
     * @return the 64-bit long value
     * @throws BufferUnderflowException       If there's not enough data to read
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    long readLong()
            throws BufferUnderflowException, ClosedIllegalStateException, ThreadingIllegalStateException;

    /**
     * Reads a 64-bit long value from the input stream without performing boundary checks.
     * Use this method with caution as it bypasses checks for data availability.
     *
     * @return the 64-bit long value
     * @throws BufferUnderflowException       If there's not enough data to read
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    default long rawReadLong()
            throws BufferUnderflowException, IllegalStateException, ClosedIllegalStateException, ThreadingIllegalStateException {
        return readLong();
    }

    /**
     * Reads up to eight remaining bytes, padding unused high bytes with zeros.
     * Advances the read position by the number of bytes consumed.
     *
     * @return the value read, or zero when no bytes remain
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    default long readIncompleteLong()
            throws ClosedIllegalStateException, ThreadingIllegalStateException {
        long left = readRemaining();
        if (left >= 8)
            return readLong();
        if (left == 4)
            return readInt() & 0xFFFFFFFFL;
        long l = 0;
        for (int i = 0, remaining = (int) left; i < remaining; i++) {
            l |= (long) readUnsignedByte() << (i * 8);
        }
        return l;

    }

    /**
     * Reads a 32-bit floating-point number from the input stream.
     *
     * @return the float value read from the stream
     * @throws BufferUnderflowException       If there's not enough data to read
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    float readFloat()
            throws BufferUnderflowException, ClosedIllegalStateException, ThreadingIllegalStateException;

    /**
     * Reads a 64-bit floating-point number from the input stream.
     *
     * @return the double value read from the stream
     * @throws BufferUnderflowException       If there's not enough data to read
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    double readDouble()
            throws BufferUnderflowException, ClosedIllegalStateException, ThreadingIllegalStateException;

    /**
     * Reads a UTF-8 string preceded by its stop-bit encoded byte length.
     * A length of -1 represents {@code null}.
     * <p>
     * If no bytes remain, this returns an empty string and does not move the read position;
     * it does not throw. A loop such as {@code while ((s = in.readUtf8()) != null)} therefore
     * never ends: check {@code readRemaining() > 0} instead.
     *
     * @return a Unicode string, {@code null} if {@code writeUtf8(null)} was called, or {@code ""} at end of input
     * @throws BufferUnderflowException    if an encoded length or its payload is incomplete
     * @throws IORuntimeException          If an IO error occurs
     * @throws ClosedIllegalStateException If the resource has been released or closed.
     * @throws ArithmeticException         If numeric overflow or underflow occurs
     */
    @Nullable
    default String readUtf8()
            throws BufferUnderflowException, IORuntimeException, ClosedIllegalStateException, ArithmeticException {
        return BytesInternal.readUtf8(this);
    }

    /**
     * Reads an 8-bit encoded string from the input stream.
     * <p>
     * If no bytes remain, this returns an empty string and does not move the read position;
     * it does not throw.
     *
     * @return an 8-bit string, {@code null} if {@code write8bit(null)} was called, or {@code ""} at end of input
     * @throws BufferUnderflowException    if an encoded length or its payload is incomplete
     * @throws IORuntimeException          If an IO error occurs
     * @throws ClosedIllegalStateException If the resource has been released or closed.
     * @throws ArithmeticException         If numeric overflow or underflow occurs
     */
    @Nullable
    default String read8bit()
            throws IORuntimeException, BufferUnderflowException, ClosedIllegalStateException, ArithmeticException {
        return BytesInternal.read8bit(this);
    }

    /**
     * Reads a UTF-8 encoded string from the input stream into the provided appendable, clearing it first.
     * This method is similar to {@code readUtf8()}, except it populates a provided appendable instead of creating a new string.
     *
     * @param sb the appendable to clear and fill with the decoded string
     * @return {@code true} if there was a String, or {@code false} if it was {@code null}.
     * If no bytes remain, the destination is left empty and {@code true} is returned without throwing.
     * @throws IORuntimeException          If an IO error occurs
     * @throws BufferUnderflowException    if an encoded length or its payload is incomplete
     * @throws ArithmeticException         If numeric overflow or underflow occurs
     * @throws ClosedIllegalStateException If the resource has been released or closed.
     * @throws IllegalArgumentException    If the appendable does not allow setting length
     */
    default <C extends Appendable & CharSequence> boolean readUtf8(@NotNull C sb)
            throws IORuntimeException, BufferUnderflowException, ArithmeticException, ClosedIllegalStateException, IllegalArgumentException {
        AppendableUtil.setLength(sb, 0);

        if (readRemaining() <= 0)
            return true;
        long len0 = readStopBit();
        if (len0 == -1)
            return false;
        int len = Maths.toUInt31(len0);
        if (len > 0)
            BytesInternal.parseUtf8(this, sb, true, len);
        return true;
    }

    /**
     * Reads a UTF-8 encoded string from the input stream into the provided Bytes, clearing it first.
     * This method is similar to {@code readUtf8()}, except it populates a provided Bytes instance instead of creating a new string.
     *
     * @param sb the Bytes instance to clear and fill with the decoded string
     * @return {@code true} if there was a String, or {@code false} if it was {@code null}.
     * If no bytes remain, the destination is left empty and {@code true} is returned without throwing.
     * @throws IORuntimeException             If an IO error occurs
     * @throws BufferUnderflowException       if an encoded length or its payload is incomplete
     * @throws ArithmeticException            If numeric overflow or underflow occurs
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    default boolean readUtf8(@NotNull Bytes<?> sb)
            throws IORuntimeException, BufferUnderflowException, ArithmeticException, ClosedIllegalStateException, ThreadingIllegalStateException {
        sb.readPositionRemaining(0, 0);
        if (readRemaining() <= 0)
            return true;
        long len0 = readStopBit();
        if (len0 == -1)
            return false;
        int len = Maths.toUInt31(len0);
        if (len > 0)
            BytesInternal.parseUtf8(this, sb, true, len);
        return true;
    }

    /**
     * Reads a UTF-8 encoded string from the input stream into the provided StringBuilder, clearing it first.
     * This method is similar to {@code readUtf8()}, except it populates a provided StringBuilder instead of creating a new string.
     *
     * @param sb the StringBuilder to clear and fill with the decoded string
     * @return {@code true} if there was a String, or {@code false} if it was {@code null}.
     * If no bytes remain, the destination is left empty and {@code true} is returned without throwing.
     * @throws IORuntimeException             If an IO error occurs
     * @throws BufferUnderflowException       if an encoded length or its payload is incomplete
     * @throws ArithmeticException            If numeric overflow or underflow occurs
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    default boolean readUtf8(@NotNull StringBuilder sb)
            throws IORuntimeException, BufferUnderflowException, ArithmeticException, ClosedIllegalStateException {
        sb.setLength(0);
        if (readRemaining() <= 0)
            return true;
        long len0 = readStopBit();
        if (len0 == -1)
            return false;
        int len = Maths.toUInt31(len0);
        if (len > 0)
            BytesInternal.parseUtf8(this, sb, true, len);
        return true;
    }

    /**
     * Reads an 8-bit encoded string into the cleared destination. If the payload is incomplete,
     * the destination is empty and the input is positioned after the length prefix.
     *
     * @param b the Bytes instance to clear and fill with the decoded string
     * @return {@code true} if there was a String, or {@code false} if it was {@code null}.
     * If no bytes remain, the destination is left empty and {@code true} is returned without throwing.
     * @throws BufferUnderflowException    if an encoded length or its payload is incomplete
     * @throws ArithmeticException         If numeric overflow or underflow occurs
     * @throws BufferOverflowException     If the buffer is full
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    default boolean read8bit(@NotNull Bytes<?> b)
            throws BufferUnderflowException, ClosedIllegalStateException, ArithmeticException, BufferOverflowException, ThreadingIllegalStateException {
        b.clear();
        if (readRemaining() <= 0)
            return true;
        long len0;
        byte b1;
        if ((b1 = rawReadByte()) >= 0) {
            len0 = b1;
        } else if (b1 == -128 && peekUnsignedByte() == 0) {
            ((StreamingDataInput) this).readSkip(1);
            return false;
        } else {
            len0 = BytesInternal.readStopBit0(this, b1);
        }

        int len = Maths.toUInt31(len0);
        if (len > readRemaining())
            throw new DecoratedBufferUnderflowException("Payload length " + len + " exceeds remaining bytes " + readRemaining());
        b.write((BytesStore) this, readPosition(), len);
        readSkip(len);
        return true;
    }

    /**
     * Reads an 8-bit encoded string from the input stream into the provided StringBuilder, clearing it first.
     *
     * @param sb the StringBuilder to clear and fill with the decoded string
     * @return {@code true} if there was a String, or {@code false} if it was {@code null}.
     * If no bytes remain, the destination is left empty and {@code true} is returned without throwing.
     * @throws IORuntimeException             If an IO error occurs
     * @throws BufferUnderflowException       if an encoded length or its payload is incomplete
     * @throws ArithmeticException            If numeric overflow or underflow occurs
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    default boolean read8bit(@NotNull StringBuilder sb)
            throws IORuntimeException, BufferUnderflowException, ArithmeticException, ClosedIllegalStateException {
        sb.setLength(0);
        if (readRemaining() <= 0)
            return true;
        long len0 = BytesInternal.readStopBit(this);
        if (len0 == -1)
            return false;
        int len = Maths.toUInt31(len0);
        try {
            AppendableUtil.parse8bit(this, sb, len);
        } catch (IOException e) {
            throw new IORuntimeException(e);
        }
        return true;
    }

    /**
     * Reads the input stream into the provided byte array.
     *
     * @param bytes the byte array to fill with the read data
     * @return the number of bytes read, or -1 if the end of the stream is reached
     * @throws BufferUnderflowException       If there's not enough data to read
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    default int read(byte[] bytes)
            throws BufferUnderflowException, IllegalStateException, ClosedIllegalStateException, ThreadingIllegalStateException {
        return read(bytes, 0, bytes.length);
    }

    /**
     * Reads the input stream into the provided byte array, starting from the given offset and reading up to the specified length.
     *
     * @param bytes the byte array to fill with the read data
     * @param off   the start offset in the byte array
     * @param len   the maximum number of bytes to read
     * @return the number of bytes read, or -1 if the end of the stream is reached
     * @throws BufferUnderflowException       If there's not enough data to read
     * @throws IllegalArgumentException       If the bytes to copy, {@code min(len, readRemaining())}, do not fit in
     *                                        {@code bytes} from {@code off}; no input is consumed
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    default int read(byte[] bytes, @NonNegative int off, @NonNegative int len)
            throws BufferUnderflowException, ClosedIllegalStateException, ThreadingIllegalStateException {
        requireNonNull(bytes);
        long remaining = readRemaining();
        if (remaining <= 0)
            return -1;
        int len2 = (int) Math.min(len, remaining);
        int i = 0;
        for (; i < len2 - 7; i += 8)
            UnsafeMemory.unsafePutLong(bytes, i + off, rawReadLong());
        for (; i < len2; i++)
            bytes[off + i] = rawReadByte();
        return len2;
    }

    /**
     * Reads the input stream into the provided char array, starting from the given offset and reading up to the specified length.
     *
     * @param bytes the char array to fill with the read data
     * @param off   the start offset in the char array
     * @param len   the maximum number of chars to read
     * @return the number of chars read, or -1 if the end of the stream is reached
     * @throws IndexOutOfBoundsException      if the offset or length is negative, or the available chars do not fit
     *                                        at the supplied offset; on rejection both cursors and the array are unchanged
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    default int read(char[] bytes, @NonNegative int off, @NonNegative int len)
            throws ClosedIllegalStateException, ThreadingIllegalStateException {
        requireNonNull(bytes);
        long remaining = readRemaining();
        if (off < 0 || off > bytes.length || len < 0)
            throw new ArrayIndexOutOfBoundsException("offset=" + off + ", length=" + len + ", capacity=" + bytes.length);
        if (remaining <= 0)
            return -1;
        int len2 = (int) Math.min(len, remaining);
        if (len2 > bytes.length - off)
            throw new ArrayIndexOutOfBoundsException("offset=" + off + ", count=" + len2 + ", capacity=" + bytes.length);
        for (int i = 0; i < len2; i++)
            bytes[off + i] = (char) readUnsignedByte();
        return len2;
    }

    /**
     * Reads the input stream into the provided ByteBuffer.
     *
     * @param buffer the ByteBuffer to fill with the read data
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    default void read(@NotNull ByteBuffer buffer)
            throws ClosedIllegalStateException, ThreadingIllegalStateException {
        requireNonNull(buffer);
        for (int i = (int) Math.min(readRemaining(), buffer.remaining()); i > 0; i--)
            buffer.put(readByte());
    }

    /**
     * Transfers as many bytes as possible from the input stream into the provided Bytes object.
     *
     * @param bytes the Bytes object to fill with the read data
     * @see StreamingDataOutput#write(BytesStore)
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    default void read(@NotNull final Bytes<?> bytes) throws ClosedIllegalStateException, ThreadingIllegalStateException {
        int length = Math.toIntExact(Math.min(readRemaining(), bytes.writeRemaining()));
        read(bytes, length);
    }

    /**
     * Transfers the specified number of bytes from the input stream into the provided Bytes object.
     *
     * @param bytes  the Bytes object to fill with the read data
     * @param length the number of bytes to read
     * @throws BufferUnderflowException       If there's not enough data to read
     * @throws BufferOverflowException        If there's not enough space in the provided Bytes object
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    default void read(@NotNull final Bytes<?> bytes,
                      @NonNegative final int length)
            throws BufferUnderflowException, BufferOverflowException, ClosedIllegalStateException, ThreadingIllegalStateException {
        requireNonNull(bytes);
        int len2 = (int) Math.min(length, readRemaining());
        int i = 0;
        for (; i < len2 - 7; i += 8)
            bytes.rawWriteLong(rawReadLong());
        for (; i < len2; i++)
            bytes.rawWriteByte(rawReadByte());
    }

    /**
     * Reads data from the input stream into the provided object, starting from the given offset.
     *
     * @param o      the object to fill with the read data
     * @param offset the start offset in the object
     * @param length the number of bytes to read
     * @throws BufferUnderflowException       If there's not enough data to read
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    default void unsafeReadObject(@NotNull Object o, @NonNegative int offset, @NonNegative int length)
            throws BufferUnderflowException, ClosedIllegalStateException, ThreadingIllegalStateException {
        requireNonNull(o);
        assert BytesUtil.isTriviallyCopyable(o.getClass(), offset, length);
        if (readRemaining() < length)
            throw new BufferUnderflowException();
        //! The raw copy reads length bytes from the unsized address, which promises only a mapping's overlap. A
        //! ChunkedMappedBytes whose range is not inside its current chunk is copied byte by byte instead: the word loop
        //! below reads through rawReadLong(), which rejects a word that straddles a zero-overlap chunk end.
        //! MappedBytesReadAcrossMappingTest#copyFromAZeroOverlapSourceAcrossItsMappingEnd copies from chunk - 13.
        if (isDirectMemory() && BytesInternal.insideCurrentStore(this, readPosition(), length)) {
            final long src = addressForRead(readPosition());
            readSkip(length); // blow up here first
            MEMORY.copyMemory(src, o, offset, length);
            return;
        }
        if (isDirectMemory()) {
            for (int i = 0; i < length; i++)
                UnsafeMemory.unsafePutByte(o, (long) offset + i, readByte());
            return;
        }
        int i = 0;
        for (; i < length - 7; i += 8)
            UnsafeMemory.unsafePutLong(o, (long) offset + i, rawReadLong());
        if (i < length - 3) {
            UnsafeMemory.unsafePutInt(o, (long) offset + i, rawReadInt());
            i += 4;
        }
        for (; i < length; i++)
            UnsafeMemory.unsafePutByte(o, (long) offset + i, rawReadByte());
    }

    /**
     * Reads data from the input stream into the memory at the provided address.
     * Insufficient logical input is rejected before consuming or copying any bytes. A failure while acquiring
     * a later mapping can leave partial output and an advanced read position.
     *
     * @param address the address of the memory to fill with the read data
     * @param length  the number of bytes to read
     * @return a reference to this object
     * @throws BufferUnderflowException       If there's not enough data to read
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    default S unsafeRead(long address, @NonNegative int length) throws ClosedIllegalStateException, ThreadingIllegalStateException {
        if (readRemaining() < length)
            throw new BufferUnderflowException();
        //! See unsafeReadObject: a mapped source whose range is not inside its current chunk is copied byte by byte,
        //! since the word loop's readLong() rejects a word that straddles a zero-overlap chunk end.
        //! MappedBytesReadAcrossMappingTest#copyFromAZeroOverlapSourceAcrossItsMappingEnd copies from chunk - 13.
        if (isDirectMemory() && BytesInternal.insideCurrentStore(this, readPosition(), length)) {
            long src = addressForRead(readPosition());
            readSkip(length);
            UnsafeMemory.copyMemory(src, address, length);
        } else if (isDirectMemory()) {
            for (int i = 0; i < length; i++)
                MEMORY.writeByte(address + i, readByte());
        } else {
            int i = 0;
            for (; i < length - 7; i += 8)
                MEMORY.writeLong(address + i, readLong());
            for (; i < length; ++i)
                MEMORY.writeByte(address + i, readByte());
        }

        return (S) this;
    }

    /**
     * Reads a volatile (concurrently mutable) integer value from the input stream.
     *
     * @return the read integer value
     * @throws BufferUnderflowException       If there's not enough data to read
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    int readVolatileInt()
            throws BufferUnderflowException, ClosedIllegalStateException, ThreadingIllegalStateException;

    /**
     * Reads a volatile (concurrently mutable) long value from the input stream.
     *
     * @return the read long value
     * @throws BufferUnderflowException       If there's not enough data to read
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    long readVolatileLong()
            throws BufferUnderflowException, ClosedIllegalStateException, ThreadingIllegalStateException;

    /**
     * Peeks (reads without moving the read pointer) the next unsigned byte from the input stream.
     *
     * @return the peeked byte value
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    int peekUnsignedByte()
            throws ClosedIllegalStateException, ThreadingIllegalStateException;

    /**
     * Reads an Enum value from the input stream.
     *
     * @param eClass the class of the Enum
     * @return the read Enum value
     * @throws IORuntimeException          If an I/O error occurs
     * @throws BufferUnderflowException    If there's not enough data to read
     * @throws ArithmeticException         If the number format is invalid
     * @throws ClosedIllegalStateException If the resource has been released or closed.
     * @throws BufferOverflowException     If there's not enough space in the buffer
     */
    @NotNull
    default <E extends Enum<E>> E readEnum(@NotNull Class<E> eClass)
            throws IORuntimeException, BufferUnderflowException, ArithmeticException, ClosedIllegalStateException, BufferOverflowException {
        return BytesInternal.readEnum(this, eClass);
    }

    /**
     * Parses a UTF-8 string from the input stream into the provided Appendable.
     *
     * @param sb            the Appendable to fill with the parsed string
     * @param encodedLength the length of the UTF-8 encoded data in bytes
     * @throws IllegalArgumentException       If an illegal argument is provided
     * @throws BufferUnderflowException       If there's not enough data to read
     * @throws UTFDataFormatRuntimeException  If the string is not valid UTF-8
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    default void parseUtf8(@NotNull Appendable sb, @NonNegative int encodedLength)
            throws IllegalArgumentException, BufferUnderflowException, UTFDataFormatRuntimeException, ClosedIllegalStateException {
        parseUtf8(sb, true, encodedLength);
    }

    /**
     * Parses a UTF-8 string from the input stream into the provided Appendable.
     *
     * @param sb     the Appendable to fill with the parsed string
     * @param utf    true if the length is the UTF-8 encoded length, false if the length is the length of chars
     * @param length the maximum number of bytes to read
     * @throws IllegalArgumentException       If an illegal argument is provided
     * @throws BufferUnderflowException       If there's not enough data to read
     * @throws UTFDataFormatRuntimeException  If the string is not valid UTF-8
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    default void parseUtf8(@NotNull Appendable sb, boolean utf, @NonNegative int length)
            throws IllegalArgumentException, BufferUnderflowException, UTFDataFormatRuntimeException, ClosedIllegalStateException {
        AppendableUtil.setLength(sb, 0);
        BytesInternal.parseUtf8(this, sb, utf, length);
    }

    /**
     * Parses a hexadecimal long value from the input stream.
     * <p>
     * Up to sixteen significant hexadecimal digits are accepted, so {@code ffffffffffffffff} is {@code -1}.
     * A longer number is rejected rather than wrapped.
     *
     * Recognises digits 0 to 9 and letters A to F in either case. Underscores are ignored.
     * A closing bracket or brace remains available to the caller. Other delimiters are consumed.
     * This reader expects the first hex digit at the current read position. A leading space or the {@code x} in
     * {@code "0x10"} terminates the field. It leaves {@link ByteStringParser#lastNumberHadDigits()} unchanged.
     *
     * @return the parsed long value
     * @throws BufferUnderflowException       If there's not enough data to read
     * @throws ArithmeticException            If the number has more than sixteen significant hexadecimal digits.
     *                                        The read position is then left inside the number.
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    default long parseHexLong()
            throws BufferUnderflowException, ArithmeticException, ClosedIllegalStateException {
        return BytesInternal.parseHexLong(this);
    }

    /**
     * Copies the data from the input stream to the provided OutputStream.
     *
     * @param out the OutputStream to copy the data to
     * @throws IOException                    If an I/O error occurs
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    void copyTo(@NotNull OutputStream out)
            throws IOException, ClosedIllegalStateException;

    /**
     * Copies the data from the input stream to the provided BytesStore.
     *
     * @param to the BytesStore to copy the data to
     * @return the number of bytes copied
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    long copyTo(@NotNull BytesStore<?, ?> to)
            throws ClosedIllegalStateException;

    /**
     * Restores all recorded histogram buckets, including any beyond an older writer's declared range.
     * The stored bucket count sets the exact sampling boundary in the destination.
     *
     * @param histogram the Histogram to fill with data
     * @throws IllegalArgumentException if the header cannot describe the recorded buckets
     * @throws BufferUnderflowException    If there's not enough data to read
     * @throws ClosedIllegalStateException If the resource has been released or closed.
     * @throws ArithmeticException         If the number format is invalid
     */
    default void readHistogram(@NotNull Histogram histogram)
            throws BufferUnderflowException, IllegalStateException, ArithmeticException, ClosedIllegalStateException {
        BytesInternal.readHistogram(this, histogram);
    }

    /**
     * Reads data from the input stream with specified length into the provided Bytes.
     *
     * @param bytes the Bytes to fill with data
     * @throws ArithmeticException            If the number format is invalid
     * @throws BufferUnderflowException       If there's not enough data to read
     * @throws BufferOverflowException        If there's not enough space in the buffer
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    default void readWithLength(@NotNull final Bytes<?> bytes)
            throws ArithmeticException, BufferUnderflowException, BufferOverflowException, ClosedIllegalStateException, ThreadingIllegalStateException {
        bytes.clear();
        int length = Maths.toUInt31(readStopBit());
        int i;
        for (i = 0; i < length - 7; i += 8)
            bytes.writeLong(readLong());
        for (; i < length; i++)
            bytes.writeByte(readByte());
    }

    /**
     * When there is no more data to read, return zero, {@code false} and empty string.
     *
     * @param lenient if true, return nothing rather than error.
     */
    void lenient(boolean lenient);

    boolean lenient();

    /**
     * Reads the unscaled integer and signed scale written by
     * {@link StreamingDataOutput#writeBigDecimal(BigDecimal)}. Negative scales represent
     * positive powers of ten, as in {@code new BigDecimal("1E+3")}.
     *
     * @return a new BigDecimal
     * @throws ArithmeticException            If the content of this Bytes object could not be successfully converted,
     *                                        including a stored scale outside the {@code int} range
     * @throws BufferUnderflowException       If the content of this Bytes object is insufficient to be successfully converted
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    @NotNull
    default BigDecimal readBigDecimal()
            throws ArithmeticException, BufferUnderflowException, IllegalStateException, ClosedIllegalStateException {
        throwExceptionIfReleased(this);
        // the scale is written as a signed int; negative scales are valid
        return new BigDecimal(readBigInteger(), Maths.toInt32(readStopBit()));
    }

    /**
     * Creates and returns a new BigInteger representing the contents of this Bytes object or {@link BigInteger#ZERO}
     * if this Bytes object is empty.
     *
     * @return a new BigInteger
     * @throws ArithmeticException            If the content of this Bytes object could not be successfully converted
     * @throws BufferUnderflowException       If the content of this Bytes object is insufficient to be successfully converted
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    @NotNull
    default BigInteger readBigInteger()
            throws ArithmeticException, BufferUnderflowException, ClosedIllegalStateException {
        throwExceptionIfReleased(this);
        int length = Maths.toUInt31(readStopBit());
        if (length == 0) {
            if (lenient()) {
                return BigInteger.ZERO;
            } else {
                throw new BufferUnderflowException();
            }
        }
        if (length > readRemaining())
            throw new DecoratedBufferUnderflowException("Payload length " + length + " exceeds remaining bytes " + readRemaining());
        byte[] bytes = new byte[length];
        read(bytes);
        return new BigInteger(bytes);
    }
}
