/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import net.openhft.chronicle.bytes.internal.BytesInternal;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BytesDecimalEdgeCasesTest {

    private static final byte SENTINEL = 'X';

    private static byte[] filled(int size) {
        byte[] data = new byte[size];
        Arrays.fill(data, SENTINEL);
        return data;
    }

    private static String formatExpected(long value, int dp) {
        String digits = value == Long.MIN_VALUE ? "9223372036854775808" : Long.toString(Math.abs(value));
        String prefix = value < 0 ? "-" : "";
        if (dp == 0) {
            return prefix + digits;
        }
        if (dp >= digits.length()) {
            StringBuilder sb = new StringBuilder(prefix).append("0.");
            for (int i = digits.length(); i < dp; i++) {
                sb.append('0');
            }
            return sb.append(digits).toString();
        }
        int split = digits.length() - dp;
        return prefix + digits.substring(0, split) + "." + digits.substring(split);
    }

    private static void assertFixedWrite(long value, int dp, int width, String expected) {
        byte[] backing = filled(Math.max(32, width + 4));
        Bytes<byte[]> bytes = Bytes.wrapForWrite(backing);
        try {
            BytesInternal.appendDecimal(bytes, value, 2, dp, width);
            byte[] actual = new byte[expected.length()];
            System.arraycopy(backing, 2, actual, 0, expected.length());
            assertEquals(expected, new String(actual), "value=" + value + " dp=" + dp + " width=" + width);
            assertEquals(SENTINEL, backing[1]);
            assertEquals(SENTINEL, backing[2 + expected.length()]);
            assertEquals(0, bytes.writePosition());
        } finally {
            bytes.releaseLast();
        }
    }

    private static void assertFixedRejectedWithoutMutation(long value, int dp, int width) {
        byte[] initial = filled(32);
        byte[] backing = initial.clone();
        Bytes<byte[]> bytes = Bytes.wrapForWrite(backing);
        try {
            assertThrows(IllegalArgumentException.class,
                    () -> BytesInternal.appendDecimal(bytes, value, 2, dp, width),
                    "value=" + value + " dp=" + dp + " width=" + width);
            assertArrayEquals(initial, backing, "output buffer mutated on failure");
            assertEquals(0, bytes.writePosition());
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    void appendDecimalHandlesLongMinAndMaxForZeroToEighteenPlaces() {
        long[] values = {Long.MIN_VALUE, Long.MIN_VALUE + 1, -123L, -1L, 0L, 1L, 123L, Long.MAX_VALUE};
        for (long value : values) {
            for (int dp = 0; dp <= 18; dp++) {
                String expected = formatExpected(value, dp);
                Bytes<?> bytes = Bytes.allocateElasticOnHeap(64);
                try {
                    BytesInternal.appendDecimal(bytes, value, dp);
                    assertEquals(expected, bytes.toString(), "ByteStringAppender value=" + value + " dp=" + dp);
                } finally {
                    bytes.releaseLast();
                }
            }
        }
    }

    @Test
    void appendDecimalRandomDataOutputHandlesExactFitAndOverflowWithoutMutation() {
        long[] values = {Long.MIN_VALUE, Long.MIN_VALUE + 1, -123L, -5L, -1L, 0L, 1L, 123L, Long.MAX_VALUE};
        for (long value : values) {
            for (int dp = 0; dp <= 18; dp++) {
                String expected = formatExpected(value, dp);
                assertFixedWrite(value, dp, expected.length(), expected);
                assertFixedRejectedWithoutMutation(value, dp, expected.length() - 1);
            }
        }
    }

    @Test
    void appendDecimalAccountsForSignAndPaddingInFixedWidth() {
        assertFixedRejectedWithoutMutation(-123L, 1, 4);
        assertFixedWrite(-123L, 1, 5, "-12.3");
        assertFixedWrite(-123L, 1, 6, "-012.3");
        assertFixedWrite(123L, 1, 5, "012.3");
        assertFixedRejectedWithoutMutation(-5L, 2, 4);
        assertFixedWrite(-5L, 2, 5, "-0.05");
        assertFixedRejectedWithoutMutation(123L, 4, 5);
        assertFixedWrite(123L, 4, 6, "0.0123");
        assertFixedWrite(Long.MIN_VALUE, 0, 21, "-09223372036854775808");
        assertFixedWrite(0L, 0, 4, "0000");
        assertFixedRejectedWithoutMutation(0L, 0, 0);
        assertFixedRejectedWithoutMutation(0L, 0, -1);
        assertFixedRejectedWithoutMutation(-1L, 1, Integer.MIN_VALUE);
        assertFixedRejectedWithoutMutation(Long.MIN_VALUE, 0, 19);
    }

    @Test
    void appendDecimalRejectsNegativeAndOverflowingDecimalPlacesWithoutMutation() {
        byte[] initial = filled(32);
        byte[] backing = initial.clone();
        Bytes<byte[]> bytes = Bytes.wrapForWrite(backing);
        try {
            assertThrows(IllegalArgumentException.class, () -> BytesInternal.appendDecimal(bytes, 1L, -1));
            assertThrows(IllegalArgumentException.class, () -> BytesInternal.appendDecimal(bytes, -1L, -1));
            assertThrows(IllegalArgumentException.class, () -> BytesInternal.appendDecimal(bytes, Long.MIN_VALUE, -1));
            assertThrows(IllegalArgumentException.class, () -> BytesInternal.appendDecimal(bytes, 1L, Integer.MIN_VALUE));
            assertArrayEquals(initial, backing);
            assertEquals(0, bytes.writePosition());
        } finally {
            bytes.releaseLast();
        }

        assertFixedRejectedWithoutMutation(1L, -1, 8);
        assertFixedRejectedWithoutMutation(-1L, -1, 8);
        assertFixedRejectedWithoutMutation(Long.MIN_VALUE, -1, 24);
        assertFixedRejectedWithoutMutation(1L, Integer.MIN_VALUE, 8);
        assertFixedRejectedWithoutMutation(1L, Integer.MAX_VALUE - 1, 8);
        assertFixedRejectedWithoutMutation(-1L, Integer.MAX_VALUE, 8);
        assertFixedRejectedWithoutMutation(-1L, Integer.MAX_VALUE, Integer.MAX_VALUE);
    }
}
