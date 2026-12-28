/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import net.openhft.chronicle.bytes.internal.ByteStringReader;
import net.openhft.chronicle.bytes.internal.BytesInternal;
import net.openhft.chronicle.core.Maths;
import net.openhft.chronicle.core.io.ClosedIllegalStateException;
import net.openhft.chronicle.core.io.IORuntimeException;
import net.openhft.chronicle.core.io.ThreadingIllegalStateException;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.Reader;
import java.math.BigDecimal;
import java.nio.BufferOverflowException;
import java.nio.BufferUnderflowException;

/**
 * Extends {@link StreamingDataInput} with helpers for parsing textual data directly from a
 * {@link Bytes} stream.  Implementations consume data from the current read position and advance it
 * as characters or numbers are parsed.
 *
 * @param <B> self type for fluent chaining
 */
public interface ByteStringParser<B extends ByteStringParser<B>> extends StreamingDataInput<B> {
    /**
     * Creates a new {@code Reader} from the byte string, assuming the byte string is
     * ISO-8859-1 encoded.
     * The reader shares this parser's read position and borrows its storage.
     * Keep the backing bytes alive until reading is complete, then release your reference.
     * Closing the reader leaves the reference count unchanged.
     * Operations on a reader whose backing bytes have been released throw {@link ClosedIllegalStateException}.
     *
     * @return a new {@code Reader} instance that can be used to read the bytes as characters.
     */
    @NotNull
    default Reader reader() {
        return new ByteStringReader(this);
    }

    /**
     * Parses a boolean token, stopping when {@code tester} returns {@code true}. The recognised
     * tokens are case-insensitive variants of {@code true/t/yes/y/1} and {@code false/f/no/n/0}.
     *
     * Leading ASCII spaces and tabs are padding unless the supplied tester treats them as delimiters.
     * A leading delimiter gives an empty field. Line breaks are passed to the tester.
     *
     * @param tester stop condition for the parse
     * @return parsed value or {@code null} if no recognised token was found
     */
    @Nullable
    default Boolean parseBoolean(@NotNull StopCharTester tester)
            throws BufferUnderflowException, ArithmeticException, ClosedIllegalStateException, ThreadingIllegalStateException {
        return BytesInternal.parseBoolean(this, tester);
    }

    /**
     * Convenience wrapper for {@link #parseBoolean(StopCharTester)} using
     * {@link StopCharTesters#NON_ALPHA_DIGIT}.
     */
    @Nullable
    default Boolean parseBoolean()
            throws BufferUnderflowException, ArithmeticException, ClosedIllegalStateException, ThreadingIllegalStateException {
        return BytesInternal.parseBoolean(this, StopCharTesters.NON_ALPHA_DIGIT);
    }

    /**
     * Parses a UTF-8 encoded string from the byte string until the provided {@code stopCharTester}
     * detects an end condition.
     *
     * @param stopCharTester a {@code StopCharTester} used to detect the end of the string.
     * @return the parsed text as a {@code String}.
     * @throws ArithmeticException            If a numeric overflow occurs.
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way.
     */
    @NotNull
    default String parseUtf8(@NotNull StopCharTester stopCharTester)
            throws ArithmeticException, ClosedIllegalStateException, ThreadingIllegalStateException {
        return BytesInternal.parseUtf8(this, stopCharTester);
    }

    /**
     * Parses a UTF-8 encoded string from the byte string until the provided {@code stopCharTester}
     * detects an end condition. The parsed string is appended to the provided {@code buffer}.
     *
     * @param buffer         the {@code Appendable} to append the parsed string to.
     * @param stopCharTester a {@code StopCharTester} used to detect the end of the string.
     * @throws BufferUnderflowException       If there is insufficient data.
     * @throws ArithmeticException            If a numeric overflow occurs.
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way.
     */
    default void parseUtf8(@NotNull Appendable buffer, @NotNull StopCharTester stopCharTester)
            throws BufferUnderflowException, ArithmeticException, ClosedIllegalStateException, ThreadingIllegalStateException {
        BytesInternal.parseUtf8(this, buffer, stopCharTester);
    }

    /**
     * Parses a UTF-8 encoded string from the byte string until the provided {@code stopCharsTester}
     * detects an end condition. The parsed string is appended to the provided {@code buffer}.
     *
     * @param buffer          the {@code Appendable} to append the parsed string to.
     * @param stopCharsTester a {@code StopCharsTester} used to detect the end of the string.
     * @throws BufferUnderflowException       If there is insufficient data.
     * @throws IORuntimeException             If an I/O error occurs.
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way.
     */
    default void parseUtf8(@NotNull Appendable buffer, @NotNull StopCharsTester stopCharsTester)
            throws BufferUnderflowException, IORuntimeException, ClosedIllegalStateException, ThreadingIllegalStateException {
        BytesInternal.parseUtf8(this, buffer, stopCharsTester);
    }

    /**
     * Parses an ISO-8859-1 encoded string from the byte string until the provided {@code stopCharTester}
     * detects an end condition. The parsed string is appended to the provided {@code buffer}.
     *
     * @param buffer         the {@code Appendable} to append the parsed string to.
     * @param stopCharTester a {@code StopCharTester} used to detect the end of the string.
     * @throws BufferUnderflowException       If there is insufficient data.
     * @throws BufferOverflowException        If the buffer's capacity was exceeded.
     * @throws ArithmeticException            If a numeric overflow occurs.
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way.
     */
    default void parse8bit(Appendable buffer, @NotNull StopCharTester stopCharTester)
            throws BufferUnderflowException, BufferOverflowException, ArithmeticException, ClosedIllegalStateException, ThreadingIllegalStateException {
        if (buffer instanceof StringBuilder)
            BytesInternal.parse8bit(this, (StringBuilder) buffer, stopCharTester);
        else
            BytesInternal.parse8bit(this, (Bytes<?>) buffer, stopCharTester);
    }

    /**
     * Parses an ISO-8859-1 encoded string from the byte string until the provided {@code stopCharTester}
     * detects an end condition.
     *
     * @param stopCharTester a {@code StopCharTester} used to detect the end of the string.
     * @return the parsed text as a {@code String}.
     * @throws BufferUnderflowException       If there is insufficient data.
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way.
     */
    default String parse8bit(@NotNull StopCharTester stopCharTester)
            throws BufferUnderflowException, ClosedIllegalStateException, ThreadingIllegalStateException {
        return BytesInternal.parse8bit(this, stopCharTester);
    }

    /**
     * Parses an ISO-8859-1 encoded string from the byte string until the provided {@code stopCharsTester}
     * detects an end condition. The parsed string is appended to the provided {@code buffer}.
     *
     * @param buffer          the {@code Appendable} to append the parsed string to.
     * @param stopCharsTester a {@code StopCharsTester} used to detect the end of the string.
     * @throws BufferUnderflowException       If there is insufficient data.
     * @throws BufferOverflowException        If the buffer's capacity was exceeded.
     * @throws ArithmeticException            If a numeric overflow occurs.
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way.
     */
    default void parse8bit(Appendable buffer, @NotNull StopCharsTester stopCharsTester)
            throws BufferUnderflowException, BufferOverflowException, ArithmeticException, ClosedIllegalStateException, ThreadingIllegalStateException {
        if (buffer instanceof StringBuilder)
            BytesInternal.parse8bit(this, (StringBuilder) buffer, stopCharsTester);
        else
            BytesInternal.parse8bit(this, (Bytes<?>) buffer, stopCharsTester);
    }

    /**
     * Parses an ISO-8859-1 encoded string from the byte string until the provided {@code stopCharsTester}
     * detects an end condition. The parsed string is appended to the provided {@code buffer}.
     *
     * @param buffer          the {@code Bytes} object to append the parsed string to.
     * @param stopCharsTester a {@code StopCharsTester} used to detect the end of the string.
     * @throws BufferUnderflowException       If there is insufficient data.
     * @throws BufferOverflowException        If the buffer's capacity was exceeded.
     * @throws ArithmeticException            If a numeric overflow occurs.
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way.
     */
    default void parse8bit(Bytes<?> buffer, @NotNull StopCharsTester stopCharsTester)
            throws BufferUnderflowException, BufferOverflowException, ArithmeticException, ClosedIllegalStateException, ThreadingIllegalStateException {
        BytesInternal.parse8bit(this, buffer, stopCharsTester);
    }

    /**
     * Parses an ISO-8859-1 encoded string from the byte string until the provided {@code stopCharsTester}
     * detects an end condition. The parsed string is appended to the provided {@code buffer}.
     *
     * @param buffer          the {@code StringBuilder} to append the parsed string to.
     * @param stopCharsTester a {@code StopCharsTester} used to detect the end of the string.
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way.
     */
    default void parse8bit(StringBuilder buffer, @NotNull StopCharsTester stopCharsTester)
            throws ClosedIllegalStateException, ThreadingIllegalStateException {
        BytesInternal.parse8bit(this, buffer, stopCharsTester);
    }

    /**
     * Parses text from the byte string as an integer. The terminating character is consumed.
     *
     * @return the parsed integer.
     * @throws BufferUnderflowException       If there is insufficient data.
     * @throws ArithmeticException            If the number is outside the range of an int, including when it is
     *                                        outside the range of a long.
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way.
     */
    default int parseInt()
            throws BufferUnderflowException, ArithmeticException, ClosedIllegalStateException, ThreadingIllegalStateException {
        return Maths.toInt32(BytesInternal.parseLong(this, true));
    }

    /**
     * Reads a decimal integer, or a hexadecimal integer beginning with {@code 0x}.
     * A closing bracket or brace immediately after integer digits stays unread. Other terminating characters
     * are consumed. If a decimal point is encountered, the reader skips the fractional digits and consumes
     * their terminator, including a closing bracket or brace.
     * <p>
     * A number outside {@code [Long.MIN_VALUE, Long.MAX_VALUE]} is rejected rather than wrapped.
     * A {@code 0x} prefixed number may have up to sixteen significant hexadecimal digits, so
     * {@code 0xFFFFFFFFFFFFFFFF} is {@code -1}.
     *
     * @return the parsed long.
     * @throws IORuntimeException             If {@code bytes.strictDecimalTokens} is enabled and a decimal field
     *                                        contains an interior sign or repeated decimal point; the malformed
     *                                        numeric token is consumed and its separator remains unread.
     * @throws BufferUnderflowException       If there is insufficient data.
     * @throws ArithmeticException            If the number is outside the range of a long. The read position is then
     *                                        left inside the number.
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way.
     */
    default long parseLong()
            throws BufferUnderflowException, ArithmeticException, ClosedIllegalStateException, ThreadingIllegalStateException {
        return BytesInternal.parseLong(this, true);
    }

    /**
     * Parses a long integer from the byte string in either standard or scientific notation. If the parsed value
     * corresponds to a valid long, it returns the value without any precision errors (unlike casting the result
     * of {@link #parseDouble()} to long).
     * Scientific-notation exponent accumulation saturates at {@code long} magnitude without wrapping and scale
     * arithmetic is checked, so an out-of-range exponent throws {@link IORuntimeException} for a non-zero mantissa
     * while a zero mantissa returns {@code 0}.
     * Input with no digits, including empty input or a sign alone, gives 0 with {@link #lastNumberHadDigits()} false.
     *
     * When {@code bytes.strictDecimalTokens} is enabled, an exponent sign applies only immediately after
     * the exponent marker, and interior signs, duplicate exponent signs or repeated decimal points fail.
     *
     * @return the parsed long.
     * @throws IORuntimeException             If the parsed value corresponds to a fractional number or to a number
     *                                        outside the long's range, or if {@code bytes.strictDecimalTokens} is
     *                                        enabled and the decimal token is malformed (consuming the malformed token
     *                                        and leaving its separator unread).
     * @throws BufferUnderflowException       If there is insufficient data.
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way.
     */
    default long parseFlexibleLong()
            throws BufferUnderflowException, IORuntimeException, ClosedIllegalStateException, ThreadingIllegalStateException {
        return BytesInternal.parseFlexibleLong(this);
    }

    /**
     * Parses text from the byte string as a floating-point number. The terminating character is consumed.
     * The number of decimal places can be retrieved with {@code lastDecimalPlaces()}.
     *
     * When {@code bytes.strictDecimalTokens} is enabled, an exponent sign applies only immediately after
     * the exponent marker, and interior signs, duplicate exponent signs or repeated decimal points fail.
     *
     * @return the parsed float, or -0.0 if there were no digits.
     * @throws IORuntimeException             If {@code bytes.strictDecimalTokens} is enabled and the decimal token
     *                                        is malformed; the malformed token is consumed and its separator remains unread.
     * @throws BufferUnderflowException       If there is insufficient data.
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way.
     */
    default float parseFloat()
            throws BufferUnderflowException, ClosedIllegalStateException, ThreadingIllegalStateException {
        return BytesInternal.parseFloat(this);
    }

    /**
     * Parses text from the byte string as a double-precision floating-point number. The terminating character is consumed.
     * The number of decimal places can be retrieved with {@code lastDecimalPlaces()}.
     * {@code NaN} and {@code Infinity} must be followed by a character that is not a letter or digit; any other text,
     * such as {@code No}, is not a number. At least one byte is consumed when any input remains.
     *
     * When {@code bytes.strictDecimalTokens} is enabled, an exponent sign applies only immediately after
     * the exponent marker, and interior signs, duplicate exponent signs or repeated decimal points fail.
     *
     * @return the parsed double, or -0.0 if there were no digits.
     * @throws IORuntimeException             If {@code bytes.strictDecimalTokens} is enabled and the decimal token
     *                                        is malformed; the malformed token is consumed and its separator remains unread.
     * @throws BufferUnderflowException       If there is insufficient data.
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way.
     */
    default double parseDouble()
            throws BufferUnderflowException, ClosedIllegalStateException, ThreadingIllegalStateException {
        return BytesInternal.parseDouble(this);
    }

    /**
     * Parses the significant digits of a decimal number from the byte string.
     * The number of decimal places can be retrieved with {@code lastDecimalPlaces()}.
     *
     * @return the significant digits as a long.
     * @throws IORuntimeException             If {@code bytes.strictDecimalTokens} is enabled and a decimal field
     *                                        contains an interior sign or repeated decimal point; the malformed
     *                                        numeric token is consumed and its separator remains unread.
     * @throws BufferUnderflowException       If there is insufficient data.
     * @throws ArithmeticException            If the significant digits are outside the range of a long.
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way.
     */
    default long parseLongDecimal()
            throws BufferUnderflowException, ClosedIllegalStateException, ThreadingIllegalStateException {
        return BytesInternal.parseLongDecimal(this);
    }

    /**
     * Returns the number of decimal places in the last parsed floating-point number
     * (from the {@link #parseDouble()} or {@link #parseLongDecimal()} methods).
     *
     * @return the number of decimal places in the last parsed number.
     */
    int lastDecimalPlaces();

    /**
     * Sets the number of decimal places in the last parsed number. If the given value is positive,
     * it is directly set; otherwise, the decimal place count is set to 0.
     *
     * @param lastDecimalPlaces the number of decimal places to set, if positive; otherwise 0.
     */
    void lastDecimalPlaces(int lastDecimalPlaces);

    /**
     * Returns whether the last parsed number had any digits.
     *
     * @return true if the last parsed number had digits, false otherwise.
     */
    boolean lastNumberHadDigits();

    /**
     * Sets whether the last parsed number had any digits.
     *
     * @param lastNumberHadDigits the new value to set, true if the last parsed number had digits, false otherwise.
     */
    void lastNumberHadDigits(boolean lastNumberHadDigits);

    /**
     * Advances the read position until {@code tester.isStopChar()} returns {@code true} or end of input
     * is reached.  The terminating character itself remains unread.
     */
    default boolean skipTo(@NotNull StopCharTester tester)
            throws ClosedIllegalStateException, ThreadingIllegalStateException {
        return BytesInternal.skipTo(this, tester);
    }

    /**
     * Parses text from the byte string as a BigDecimal.
     *
     * @return the parsed BigDecimal.
     * @throws ArithmeticException            If a numerical overflow occurs during the operation.
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way.
     */
    @NotNull
    default BigDecimal parseBigDecimal()
            throws ArithmeticException, ClosedIllegalStateException, ThreadingIllegalStateException {
        return new BigDecimal(parseUtf8(StopCharTesters.NUMBER_END));
    }

    /**
     * Parses a strict ASCII decimal token (optional sign, digits, optional fractional part) up to the next
     * stop character and returns an exact fixed-point value scaled by {@code 10^scale} without IEEE-754 loss.
     *
     * @param tester stop condition terminating the token
     * @param scale  non-negative target decimal scale (0..18)
     * @return unscaled {@code long} equal to {@code parsed * 10^scale}
     * @throws IllegalArgumentException       If the token is malformed, empty, or overflows {@code long}.
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way.
     */
    default long parseScaledLongStrict(@NotNull StopCharTester tester, int scale)
            throws IllegalArgumentException, ClosedIllegalStateException, ThreadingIllegalStateException {
        return BytesInternal.parseScaledLongStrict(this, tester, scale);
    }

    /**
     * Parses a strict ASCII decimal token using {@link StopCharTesters#NUMBER_END}.
     *
     * @param scale non-negative target decimal scale (0..18)
     * @return unscaled {@code long} equal to {@code parsed * 10^scale}
     */
    default long parseScaledLongStrict(int scale)
            throws IllegalArgumentException, ClosedIllegalStateException, ThreadingIllegalStateException {
        return parseScaledLongStrict(StopCharTesters.NUMBER_END, scale);
    }
}
