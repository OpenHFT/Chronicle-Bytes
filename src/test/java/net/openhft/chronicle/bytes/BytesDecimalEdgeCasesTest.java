/*
 * Copyright 2013-2026 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BytesDecimalEdgeCasesTest {

    @Test
    void appendDecimalHandlesLongMinValueForZeroToEighteenPlaces() {
        String minDigits = "9223372036854775808"; // 19 digits
        for (int dp = 0; dp <= 18; dp++) {
            String expected;
            if (dp == 0) {
                expected = "-" + minDigits;
            } else {
                int split = minDigits.length() - dp;
                expected = "-" + minDigits.substring(0, split) + "." + minDigits.substring(split);
            }
            Bytes<?> bytes = Bytes.allocateElasticOnHeap(64);
            try {
                net.openhft.chronicle.bytes.internal.BytesInternal.appendDecimal(bytes, Long.MIN_VALUE, dp);
                assertEquals(expected, bytes.toString(), "ByteStringAppender appendDecimal dp=" + dp);
            } finally {
                bytes.releaseLast();
            }
        }
        String maxDigits = "9223372036854775807";
        for (int dp = 0; dp <= 18; dp++) {
            String expected = dp == 0 ? maxDigits
                    : maxDigits.substring(0, maxDigits.length() - dp) + "." + maxDigits.substring(maxDigits.length() - dp);
            Bytes<?> bytes = Bytes.allocateElasticOnHeap(64);
            try {
                net.openhft.chronicle.bytes.internal.BytesInternal.appendDecimal(bytes, Long.MAX_VALUE, dp);
                assertEquals(expected, bytes.toString(), "ByteStringAppender appendDecimal MAX dp=" + dp);
            } finally {
                bytes.releaseLast();
            }
        }
    }

    @Test
    void appendDecimalRandomDataOutputHandlesLongMinValueForOneToEighteenPlaces() {
        String minDigits = "9223372036854775808";
        for (int dp = 1; dp <= 18; dp++) {
            int split = minDigits.length() - dp;
            String expected = "-" + minDigits.substring(0, split) + "." + minDigits.substring(split);
            Bytes<?> bytes = Bytes.allocateElasticOnHeap(64);
            try {
                bytes.ensureCapacity(32);
                bytes.writePosition(0);
                // fixed-width overload via BytesInternal
                net.openhft.chronicle.bytes.internal.BytesInternal.appendDecimal(bytes, Long.MIN_VALUE, 0, dp, expected.length());
                bytes.readPosition(0);
                bytes.writePosition(expected.length());
                assertEquals(expected, bytes.toString(), "RandomDataOutput appendDecimal dp=" + dp);
            } finally {
                bytes.releaseLast();
            }
        }
    }

}
