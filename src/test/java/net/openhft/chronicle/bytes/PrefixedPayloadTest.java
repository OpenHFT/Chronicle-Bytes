/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import java.math.BigInteger;
import java.nio.BufferUnderflowException;
import net.openhft.chronicle.core.io.IORuntimeException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PrefixedPayloadTest {
    public static class Message implements BytesMarshallable {
        public Bytes<?> data;
    }

    @Test
    void incompleteStringWaitsBeforeCopying() {
        Bytes<?> in = Bytes.allocateElasticOnHeap(16);
        Bytes<?> destination = mock(Bytes.class);
        try {
            in.write8bit("desk").writeInt(17);
            long end = in.writePosition();
            in.readLimit(3);
            assertThrows(BufferUnderflowException.class, () -> in.read8bit(destination));
            verify(destination, never()).write(any(BytesStore.class), anyLong(), anyLong());
            assertEquals(1, in.readPosition());
            in.readLimit(end);
            in.readPosition(0);
            assertEquals("desk", in.read8bit());
            assertEquals(17, in.readInt());
        } finally {
            in.releaseLast();
        }
    }

    @Test
    void incompleteIntegerStopsBeforeRequestingAnArrayRead() {
        BytesStore<?, ?> store = BytesStore.wrap(new byte[16]);
        Bytes<?> in = new OnHeapBytes(store, false) {
            @Override
            public int read(byte[] destination) {
                throw new AssertionError("integer reader requested a partial payload");
            }
        };
        try {
            in.writeBigInteger(BigInteger.valueOf(65537));
            in.readLimit(in.writePosition() - 1);
            assertThrows(BufferUnderflowException.class, in::readBigInteger);
            assertEquals(1, in.readPosition());
        } finally {
            in.releaseLast();
            store.releaseLast();
        }
    }

    @Test
    void incompleteFieldPreservesItsExistingDestination() {
        BytesIn<?> in = mock(BytesIn.class);
        when(in.readStopBit()).thenReturn(3L);
        when(in.readRemaining()).thenReturn(2L);
        Message target = new Message();
        target.data = Bytes.from("old");
        try {
            IORuntimeException error = assertThrows(IORuntimeException.class, () -> target.readMarshallable(in));
            assertInstanceOf(BufferUnderflowException.class, error.getCause());
            assertEquals("old", target.data.toString());
        } finally {
            target.data.releaseLast();
        }
    }

    @Test
    void completeIntegerAndMarshalledFieldLeaveTheNextValueReadable() {
        Bytes<?> in = Bytes.allocateElasticOnHeap(32);
        Message source = new Message();
        Message target = new Message();
        source.data = Bytes.from("desk");
        BigInteger value = BigInteger.ONE.shiftLeft(80).negate();
        try {
            in.writeBigInteger(value);
            source.writeMarshallable(in);
            in.writeInt(17);
            assertEquals(value, in.readBigInteger());
            target.readMarshallable(in);
            assertEquals("desk", target.data.toString());
            assertEquals(17, in.readInt());
        } finally {
            in.releaseLast();
            source.data.releaseLast();
            if (target.data != null)
                target.data.releaseLast();
        }
    }
}
