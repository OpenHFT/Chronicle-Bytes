/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import net.openhft.chronicle.bytes.internal.BytesInternal;
import net.openhft.chronicle.core.io.IORuntimeException;
import org.junit.jupiter.api.Test;
import java.nio.BufferUnderflowException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StopBitLengthWindowTest {
    @Test
    void aTenBytePrefixMakesNoEleventhRead() {
        StreamingDataInput<?> input = mock(StreamingDataInput.class);
        when(input.readRemaining()).thenReturn(10L);
        int[] reads = {1};
        when(input.rawReadByte()).thenAnswer(call -> {
            if (++reads[0] > 10)
                throw new AssertionError("decoder requested another byte");
            return (byte) 0x80;
        });
        assertThrows(IORuntimeException.class, () -> BytesInternal.readStopBit0(input, -128));
        assertEquals(10, reads[0]);
    }

    @Test
    void absoluteDecodersBoundTheWidthBeforeReadingTheNextField() {
        BytesStore<?, ?> store = BytesStore.wrap(new byte[16]);
        Bytes<?> input = new OnHeapBytes(store, false) {
            @Override
            public byte readByte(long offset) {
                if (offset >= 10)
                    throw new AssertionError("decoder requested the next field");
                return (byte) 0x80;
            }
        };
        try {
            input.writePosition(12);
            StringBuilder destination = new StringBuilder();
            assertThrows(IORuntimeException.class, () -> input.readUtf8(0, destination));
            assertThrows(IORuntimeException.class, () -> input.readUtf8Limited(0, destination, 8));
            assertEquals(0, input.readPosition());
        } finally {
            input.releaseLast();
            store.releaseLast();
        }
    }

    @Test
    void limitedUtf8AcceptsOnlyTheNullMarkerAsANegativeLength() {
        Bytes<?> input = Bytes.allocateElasticOnHeap();
        try {
            input.writeInt(17);
            long nullOffset = input.writePosition();
            input.writeStopBit(-1L);
            long field = input.writePosition();
            input.writeStopBit(-2L);
            long following = input.writePosition();
            input.writeInt(19);
            StringBuilder destination = new StringBuilder("old");
            assertEquals(~field, input.readUtf8Limited(nullOffset, destination, 12));
            assertEquals(0, destination.length());
            assertThrows(IORuntimeException.class, () -> input.readUtf8Limited(field, destination, 12));
            assertThrows(ArithmeticException.class, () -> input.readUtf8(field, destination));
            assertEquals(19, input.readInt(following));
            assertEquals(0, input.readPosition());
        } finally {
            input.releaseLast();
        }
    }
    @Test
    void sequentialContinuationWaitsForTheNextByte() {
        StreamingDataInput<?> input = mock(StreamingDataInput.class);
        when(input.readRemaining()).thenReturn(0L);
        assertThrows(BufferUnderflowException.class, () -> BytesInternal.readStopBit0(input, -127));
        verify(input, never()).rawReadByte();
    }

    @Test
    void absoluteReadersStopAtTheDeclaredPrefixWindow() {
        BytesStore<?, ?> store = BytesStore.wrap(new byte[16]);
        Bytes<?> input = new OnHeapBytes(store, false) {
            @Override
            public byte readByte(long offset) {
                if (offset >= readLimit())
                    throw new AssertionError("attempted to read outside the frame");
                return super.readByte(offset);
            }
        };
        try {
            input.writePosition(8).writeByte((byte) 0x81);
            StringBuilder buffer = new StringBuilder("previous");
            assertThrows(BufferUnderflowException.class, () -> input.readUtf8(8, buffer));
            assertThrows(BufferUnderflowException.class, () -> input.readUtf8Limited(8, buffer, 256));
            assertEquals(0, buffer.length());
            assertEquals(0, input.readPosition());
        } finally {
            input.releaseLast();
            store.releaseLast();
        }
    }

    @Test
    void validMultibyteTextAndTheFollowingFieldRemainReadable() {
        Bytes<?> input = Bytes.allocateElasticOnHeap();
        try {
            StringBuilder text = new StringBuilder();
            for (int i = 0; i < 80; i++)
                text.append('\u00e9');
            input.writeLong(17);
            input.writeUtf8(text);
            long next = input.writePosition();
            input.writeLong(19);
            StringBuilder decoded = new StringBuilder();
            assertEquals(next, input.readUtf8Limited(8, decoded, 160));
            assertEquals(text.toString(), decoded.toString());
            assertEquals(next, input.readUtf8(8, decoded));
            assertEquals(0, input.readPosition());
            assertEquals(19L, input.readLong(next));
            input.readPosition(8);
            assertEquals(160, input.readStopBit());
            assertEquals(10L, input.readPosition());
        } finally {
            input.releaseLast();
        }
    }

    @Test
    void longExtremaAndTheNullMarkerKeepTheirExistingEncodings() {
        Bytes<?> input = Bytes.allocateElasticOnHeap();
        try {
            for (long value : new long[]{Long.MAX_VALUE, Long.MIN_VALUE, -1, 0, 17})
                input.writeStopBit(value);
            for (long value : new long[]{Long.MAX_VALUE, Long.MIN_VALUE, -1, 0, 17})
                assertEquals(value, input.readStopBit());
            assertEquals(0, input.readRemaining());
        } finally {
            input.releaseLast();
        }
    }
}
