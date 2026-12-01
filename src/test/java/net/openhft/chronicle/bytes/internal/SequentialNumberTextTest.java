/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes.internal;

import net.openhft.chronicle.bytes.Bytes;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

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
}
