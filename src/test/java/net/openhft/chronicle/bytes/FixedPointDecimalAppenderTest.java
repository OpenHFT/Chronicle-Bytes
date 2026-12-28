/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FixedPointDecimalAppenderTest {

    @Test
    void exactRoundTripAvoidsIeeeDoublePrecisionLoss() {
        Bytes<?> bytes = Bytes.allocateElasticOnHeap(128);
        try {
            long largeExact = 9_007_199_254_740_993L;
            bytes.appendFixedPoint(largeExact, 0).append('|');
            bytes.appendFixedPoint(12_345_678L, 4).append('|');
            bytes.appendFixedPoint(-1L, 4).append('|');
            bytes.appendFixedPoint(100_0000L, 4).append('|');
            bytes.appendFixedPoint(Long.MIN_VALUE, 4).append('|');

            assertEquals("9007199254740993|1234.5678|-0.0001|100|-922337203685477.5808|", bytes.toString());

            StopCharTester pipe = ch -> ch == '|';
            assertEquals(largeExact, bytes.parseScaledLongStrict(pipe, 0));
            assertEquals('|', bytes.readByte());
            assertEquals(12_345_678L, bytes.parseScaledLongStrict(pipe, 4));
            assertEquals('|', bytes.readByte());
            assertEquals(-1L, bytes.parseScaledLongStrict(pipe, 4));
            assertEquals('|', bytes.readByte());
            assertEquals(100_0000L, bytes.parseScaledLongStrict(pipe, 4));
            assertEquals('|', bytes.readByte());
            assertEquals(Long.MIN_VALUE, bytes.parseScaledLongStrict(pipe, 4));
            assertEquals('|', bytes.readByte());
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    void strictParserRejectsInvalidTokensAndOverflow() {
        StopCharTester comma = ch -> ch == ',';
        for (String bad : new String[]{"", "NaN", "1.23e4", "1.23456", "-922337203685478", "+.", "12abc"}) {
            Bytes<?> b = Bytes.from(bad + ",");
            try {
                assertThrows(IllegalArgumentException.class, () -> b.parseScaledLongStrict(comma, 4), bad);
            } finally {
                b.releaseLast();
            }
        }
    }
}
