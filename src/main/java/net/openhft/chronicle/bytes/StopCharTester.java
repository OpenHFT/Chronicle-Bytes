/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import net.openhft.chronicle.bytes.util.EscapingStopCharTester;
import org.jetbrains.annotations.NotNull;

/**
 * A functional interface for defining a strategy to identify stop characters during string parsing.
 * It allows customization of the end condition for the parsing operation.
 */
@FunctionalInterface
public interface StopCharTester {

    /**
     * Tests if the provided character should be regarded as a stop character during a string parsing operation.
     * When the UTF-8 parser reads a four-byte character, it passes the complete Unicode code point.
     *
     * <p>
     * Note: For safety reasons, a character of value 0 should either return true (i.e., be considered a stop character)
     * or throw an IllegalStateException. This is to prevent issues with null-terminated strings.
     *
     * @param ch the character to be tested. If ch is 0, the method should return true or throw an exception.
     * @return true if the provided character is a stop character, false otherwise.
     */
    boolean isStopChar(int ch);

    /**
     * Resets per-input state before an independent parse. Parsers never reset automatically;
     * callers own tester reuse and choose the reset boundary (omit this call when continuing
     * the same input across parsing calls).
     * The default implementation does nothing for stateless testers.
     */
    default void reset() {
    }

    /**
     * Returns a new {@link EscapingStopCharTester} that respects escape characters.
     * This allows for parsing scenarios where certain stop characters should be ignored if they are escaped.
     * <p>
     * The returned tester is stateful: a backslash at the end of one parse escapes the first character of the
     * next parse with the same instance. Call {@link #reset()} on the returned tester before an independent parse.
     *
     * @return a new {@link EscapingStopCharTester} that takes escape characters into account.
     */
    @NotNull
    default StopCharTester escaping() {
        return new EscapingStopCharTester(this);
    }
}
