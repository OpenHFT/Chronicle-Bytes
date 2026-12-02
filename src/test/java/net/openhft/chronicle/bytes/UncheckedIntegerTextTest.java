/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import org.junit.jupiter.api.Test;
import java.nio.BufferOverflowException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class UncheckedIntegerTextTest {
    @Test
    @SuppressWarnings("deprecation")
    void ordinaryIntegersUseIntegerSyntaxInEitherSuffixMode() {
        for (boolean suffix : new boolean[]{false, true}) {
            Bytes<?> checked = Bytes.allocateElasticDirect(128);
            Bytes<?> view = Bytes.allocateElasticDirect(128).unchecked(true);
            try {
                checked.fpAppend0(suffix);
                checked.append(12).append(',').append(-34L);
                view.fpAppend0(suffix);
                view.append(12).append(',').append(-34L);
                assertEquals("12,-34", checked.toString());
                assertEquals(checked.toString(), view.toString());
                view.append(',').append(12.0);
                assertEquals(suffix ? "12,-34,12.0" : "12,-34,12", view.toString());
            } finally {
                view.releaseLast();
                checked.releaseLast();
            }
        }
    }

    @Test
    void respectsTheFixedUncheckedWindowEvenWithAnElasticBacking() {
        for (long value : new long[]{0, 12, -34, Integer.MIN_VALUE, Long.MIN_VALUE, Long.MAX_VALUE}) {
            Bytes<?> view = Bytes.allocateElasticDirect(64).unchecked(true);
            try {
                String text = Long.toString(value);
                long capacity = view.capacity();
                long limit = capacity - 1;
                view.writeByte(limit, (byte) 'X');
                view.writePosition(limit - text.length() + 1).writeLimit(limit);
                long position = view.writePosition();
                assertThrows(BufferOverflowException.class, () -> append(view, value));
                assertEquals(position, view.writePosition());
                view.writePosition(position - 1).readPosition(position - 1);
                append(view, value);
                assertEquals(limit, view.writePosition());
                assertEquals(text, view.toString());
                assertEquals('X', view.readUnsignedByte(limit));
                assertEquals(capacity, view.realCapacity());
            } finally {
                view.releaseLast();
            }
        }
    }

    private static void append(Bytes<?> view, long value) {
        if (value == (int) value)
            view.append((int) value);
        else
            view.append(value);
    }
}
