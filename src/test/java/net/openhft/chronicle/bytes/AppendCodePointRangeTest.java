/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AppendCodePointRangeTest {
    @Test
    void rejectsInvalidValuesBeforeWriting() {
        Bytes<?> out = Bytes.allocateElasticOnHeap();
        try {
            out.writeByte((byte) 0x42);
            for (int invalid : new int[]{Integer.MIN_VALUE, -1, 0x110000, Integer.MAX_VALUE}) {
                assertThrows(IllegalArgumentException.class, () -> out.appendUtf8(invalid));
                assertEquals(1, out.writePosition());
                assertArrayEquals(new byte[]{0x42}, out.toByteArray());
            }
        } finally {
            out.releaseLast();
        }
    }

    @Test
    void retainsExistingSurrogateAndMaximumEncodings() {
        Bytes<?> out = Bytes.allocateElasticOnHeap();
        try {
            out.appendUtf8(0xD800);
            out.appendUtf8(Character.MAX_CODE_POINT);
            assertArrayEquals(new byte[]{(byte) 0xed, (byte) 0xa0, (byte) 0x80,
                    (byte) 0xf4, (byte) 0x8f, (byte) 0xbf, (byte) 0xbf}, out.toByteArray());
        } finally {
            out.releaseLast();
        }
    }
}
