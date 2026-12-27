/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import net.openhft.chronicle.core.io.IORuntimeException;
import org.junit.jupiter.api.Test;

import java.nio.BufferUnderflowException;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Utf8WindowReviewTest {
    @Test
    void compareMustRejectTenContinuationBytesWithoutRequestingTheNextField() {
        checkReadCount(true);
    }

    @Test
    void absoluteReaderStopsAfterTenContinuationBytes() {
        checkReadCount(false);
    }

    private void checkReadCount(boolean compare) {
        byte[] data = new byte[11];
        Arrays.fill(data, 0, 10, (byte) 0x80);
        data[10] = 42;
        AtomicInteger reads = new AtomicInteger();
        BytesStore<?, ?> store = BytesStore.wrap(data);
        Bytes<?> input = new OnHeapBytes(store, false) {
            @Override
            public byte readByte(long offset) {
                reads.incrementAndGet();
                return super.readByte(offset);
            }
        };
        try {
            input.writePosition(11);
            if (compare)
                assertThrows(IORuntimeException.class, () -> input.compareUtf8(0, "x"));
            else
                assertThrows(IORuntimeException.class, () -> input.readUtf8(0, new StringBuilder()));
            assertEquals(0, input.readPosition());
            assertEquals(10, reads.get());
        } finally {
            input.releaseLast();
            store.releaseLast();
        }
    }

    @Test
    void multiByteLengthHonoursOffsetsAndTruncatedLimits() {
        for (boolean direct : new boolean[]{true, false}) {
            Bytes<?> input = direct ? Bytes.allocateElasticDirect() : Bytes.allocateElasticOnHeap();
            try {
                StringBuilder text = new StringBuilder();
                for (int length : new int[]{127, 128, 129, 16383, 16384}) {
                    input.clear().writeInt(7);
                    char[] chars = new char[length - 4];
                    Arrays.fill(chars, 'a');
                    String value = new String(chars) + "\ud83d\ude00";
                    input.writeUtf8(value);
                    long end = input.writePosition();
                    input.writeInt(19);
                    assertEquals(end, input.readUtf8(4, text));
                    assertEquals(value, text.toString());
                    assertEquals(19, input.readInt(end));
                    assertTrue(input.compareUtf8(4, value));
                    input.readLimit(end - 1);
                    assertThrows(BufferUnderflowException.class, () -> input.readUtf8(4, text));
                    assertEquals(0, input.readPosition());
                }
            } finally {
                input.releaseLast();
            }
        }
    }
}
