/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import net.openhft.chronicle.bytes.internal.BytesInternal;
import org.junit.jupiter.api.Test;
import java.nio.BufferUnderflowException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StopBitLengthWindowTest {
    @Test
    void sequentialContinuationWaitsForTheNextByte() {
        StreamingDataInput<?> input = mock(StreamingDataInput.class);
        when(input.readRemaining()).thenReturn(0L);
        assertThrows(BufferUnderflowException.class, () -> BytesInternal.readStopBit0(input, -127));
        verify(input, never()).rawReadByte();
    }

    @Test
    void absoluteReadersStopAtTheDeclaredPrefixWindow() {
        RandomDataInput input = mock(RandomDataInput.class);
        doCallRealMethod().when(input).readUtf8(anyLong(), any(StringBuilder.class));
        doCallRealMethod().when(input).readUtf8Limited(anyLong(), any(StringBuilder.class), anyInt());
        when(input.readLimit()).thenReturn(9L);
        when(input.readByte(8)).thenReturn((byte) 0x81);
        StringBuilder buffer = new StringBuilder("previous");
        assertThrows(BufferUnderflowException.class, () -> input.readUtf8(8, buffer));
        assertThrows(BufferUnderflowException.class, () -> input.readUtf8Limited(8, buffer, 256));
        verify(input, never()).readByte(9);
        assertEquals(0, buffer.length());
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
