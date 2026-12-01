/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import net.openhft.chronicle.bytes.internal.BytesInternal;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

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

    @Test
    void rejectsNonPositiveWidthsBeforeCallingTheDestination() {
        RandomDataOutput<?> output = mock(RandomDataOutput.class);
        for (int width : new int[]{0, -1, Integer.MIN_VALUE})
            assertThrows(IllegalArgumentException.class, () -> BytesInternal.append(output, 1, 7, width));
        verifyNoInteractions(output);
    }

    @Test
    void rejectsAnUnrepresentableValueBeforeCallingTheDestination() {
        RandomDataOutput<?> output = mock(RandomDataOutput.class);
        long limit = 1;
        for (int n = 1; n <= 18; n++) {
            limit *= 10;
            final int width = n;
            final long firstTooLarge = limit;
            assertThrows(IllegalArgumentException.class, () -> BytesInternal.append(output, 1, firstTooLarge, width));
            assertThrows(IllegalArgumentException.class, () -> BytesInternal.append(output, 1, -firstTooLarge, width + 1));
        }
        assertThrows(IllegalArgumentException.class, () -> BytesInternal.append(output, 1, Long.MIN_VALUE, 19));
        verifyNoInteractions(output);
    }

    @Test
    void rejectsNegativeScaleBeforeCallingTheDestination() {
        RandomDataOutput<?> output = mock(RandomDataOutput.class);
        for (int scale : new int[]{-1, -2, Integer.MIN_VALUE}) {
            assertThrows(IllegalArgumentException.class,
                    () -> BytesInternal.appendDecimal(output, -12345L, 1, scale, 10));
        }
        verifyNoInteractions(output);
    }

    @Test
    void publicDoubleWriterKeepsTheRecordAfterANegativeScale() {
        Bytes<?> record = Bytes.from("[__________]42");
        try {
            for (int scale : new int[]{-1, -2, Integer.MIN_VALUE}) {
                assertThrows(IllegalArgumentException.class, () -> record.append(1, -12.5, scale, 10));
                assertEquals("[__________]42", record.toString());
                assertEquals(0L, record.readPosition());
                assertEquals(14L, record.writePosition());
            }
        } finally {
            record.releaseLast();
        }
    }

    @Test
    void acceptsTheTaggedBinaryPositionOfAHexDump() {
        HexDumpBytes bytes = new HexDumpBytes();
        try {
            bytes.writeByte((byte) '[');
            long fieldPosition = bytes.writePosition();
            for (int i = 0; i < 3; i++)
                bytes.writeByte((byte) '_');
            bytes.writeByte((byte) ']');
            long end = bytes.writePosition();
            bytes.append(fieldPosition, -7L, 3);
            assertEquals(end, bytes.writePosition());
            for (int i = 0; i < 5; i++)
                assertEquals("[-07]".charAt(i), bytes.readUnsignedByte(i));
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    void remainsUsableAfterARejectedField() {
        Bytes<?> record = Bytes.from("[abc]42");
        try {
            assertThrows(IllegalArgumentException.class, () -> record.append(1, -123, 3));
            assertEquals("[abc]42", record.toString());
            record.append(1, -9, 3);
            assertEquals("[-09]42", record.toString());
        } finally {
            record.releaseLast();
        }
    }
}
