/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes.internal;

import net.openhft.chronicle.bytes.ByteStringAppender;
import net.openhft.chronicle.bytes.Bytes;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class SequentialNumberTextTest {

    @Test
    void minimumLongKeepsItsDigitsAtEachScale() {
        Bytes<?> text = Bytes.allocateElasticOnHeap();
        try {
            for (int scale : new int[]{0, 1, 2, 18, 19, 20}) {
                for (long value : new long[]{Long.MIN_VALUE, -123, 0, 123, Long.MAX_VALUE}) {
                    text.clear().append('[').appendDecimal(value, scale).append(']');
                    assertEquals("[" + BigDecimal.valueOf(value, scale).toPlainString() + "]",
                            text.toString());
                }
            }
        } finally {
            text.releaseLast();
        }
    }

    @Test
    void nonFiniteValuesUseOrdinarySpelling() {
        Bytes<?> text = Bytes.allocateElasticOnHeap();
        try {
            for (double value : new double[]{Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
                for (int scale : new int[]{0, 2, 18, 19}) {
                    text.clear().append(value, scale).append('|');
                    assertEquals(Double.toString(value) + "|", text.toString());
                }
            }
        } finally {
            text.releaseLast();
        }
    }

    @Test
    void negativeIntegralScaleIsRejectedBeforeOutput() {
        ByteStringAppender<?> output = mock(ByteStringAppender.class);
        assertThrows(IllegalArgumentException.class, () -> BytesInternal.appendDecimal(output, -12, -1));
        verifyNoInteractions(output);
    }
}
