/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import java.nio.BufferUnderflowException;
import net.openhft.chronicle.bytes.internal.BytesInternal;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TextReadRangeTest {
    @Test
    void sequentialDecodersWaitForAllCharacters() {
        StreamingDataInput<?> in = mock(StreamingDataInput.class);
        when(in.readRemaining()).thenReturn(2L);
        StringBuilder text = new StringBuilder("previous");
        StringBuffer buffer = new StringBuffer("previous");
        assertThrows(BufferUnderflowException.class, () -> BytesInternal.parseUtf81(in, text, true, 3));
        assertThrows(BufferUnderflowException.class, () -> BytesInternal.parse8bit1(in, text, 3));
        assertThrows(BufferUnderflowException.class, () -> BytesInternal.parse8bit1(in, buffer, 3));
        verify(in, never()).rawReadByte();
        verify(in, never()).readUnsignedByte();
        assertEquals("previous", text.toString());
        assertEquals("previous", buffer.toString());
    }

    @Test
    void absoluteDecodersRespectTheStoresStartAndEnd() throws Exception {
        RandomDataInput in = mock(RandomDataInput.class);
        when(in.start()).thenReturn(8L);
        when(in.realCapacity()).thenReturn(12L);
        StringBuffer text = new StringBuffer();
        assertThrows(BufferUnderflowException.class, () -> BytesInternal.parseUtf81(in, 7, text, 1));
        assertThrows(BufferUnderflowException.class, () -> BytesInternal.parse8bit1(7, in, text, 1));
        BytesInternal.parseUtf81(in, 12, text, 0);
        BytesInternal.parse8bit1(12, in, text, 0);
        verify(in, never()).readUnsignedByte(anyLong());
        assertEquals(0, text.length());
    }

    @Test
    void absoluteReadsUsePhysicalCapacityAndRetainTheCursor() throws Exception {
        for (boolean direct : new boolean[]{false, true}) {
            Bytes<?> in = direct ? Bytes.allocateDirect(16) : Bytes.allocateElasticOnHeap(16);
            try {
                in.write8bit("desk");
                in.writeInt(17);
                in.readPosition(2);
                StringBuilder text = new StringBuilder();
                BytesInternal.parseUtf8(in.bytesStore(), 1L, text, true, 4);
                assertEquals("desk", text.toString());
                text.setLength(0);
                BytesInternal.parse8bit(1L, in.bytesStore(), text, 4);
                assertEquals("desk", text.toString());
                assertEquals(2L, in.readPosition());
                assertEquals(17, in.readInt(5));
            } finally {
                in.releaseLast();
            }
        }
    }
}
