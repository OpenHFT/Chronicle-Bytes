/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FixedIntegerFieldTest {
    @Test
    void writesTheMinimumLongAtANonzeroOffset() {
        for (Bytes<?> bytes : new Bytes<?>[]{Bytes.allocateElasticOnHeap(), Bytes.allocateElasticDirect()}) {
            try {
                for (int width : new int[]{20, 21, 24}) {
                    for (long value : new long[]{Long.MIN_VALUE, Long.MIN_VALUE + 1, Long.MAX_VALUE, -7, 0}) {
                        bytes.clear().append('[');
                        for (int i = 0; i < width; i++)
                            bytes.append('_');
                        bytes.append(']');
                        bytes.readPosition(1);
                        long writePosition = bytes.writePosition();
                        bytes.append(1, value, width);
                        String digits = Long.toString(value);
                        StringBuilder expected = new StringBuilder(value < 0 ? "-" : "");
                        for (int i = digits.length(); i < width; i++)
                            expected.append('0');
                        expected.append(value < 0 ? digits.substring(1) : digits).append(']');
                        assertEquals(expected.toString(), bytes.toString());
                        assertEquals('[', bytes.readUnsignedByte(0));
                        assertEquals(1L, bytes.readPosition());
                        assertEquals(writePosition, bytes.writePosition());
                    }
                }
            } finally {
                bytes.releaseLast();
            }
        }
    }
}
