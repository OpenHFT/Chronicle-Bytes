/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes.ref;

import net.openhft.chronicle.bytes.Bytes;
import net.openhft.chronicle.bytes.BytesStore;
import net.openhft.chronicle.bytes.BytesTestCommon;
import org.junit.jupiter.api.Test;

import java.nio.BufferOverflowException;
import java.nio.BufferUnderflowException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

class BinaryArrayIndexTest extends BytesTestCommon {
    @Test
    void intReadAccessorsRejectOutOfBoundsIndices() {
        BytesStore<?, ?> store = storeWithOneElement();
        try (BinaryIntArrayReference array = new BinaryIntArrayReference()) {
            array.bytesStore(store, 0, 20);
            clearInvocations((Object) store);
            assertAll(
                    () -> assertThrows(BufferUnderflowException.class, () -> array.getValueAt(1)),
                    () -> assertThrows(BufferUnderflowException.class, () -> array.getValueAt(-1)),
                    () -> assertThrows(BufferUnderflowException.class, () -> array.getVolatileValueAt(1)),
                    () -> assertThrows(BufferUnderflowException.class, () -> array.getVolatileValueAt(-1))
            );
            verify(store, never()).readInt(anyLong());
            verify(store, never()).readVolatileInt(anyLong());
        }
    }

    @Test
    void intWriteAccessorsRejectOutOfBoundsIndices() {
        BytesStore<?, ?> store = storeWithOneElement();
        try (BinaryIntArrayReference array = new BinaryIntArrayReference();
             BinaryIntReference item = new BinaryIntReference()) {
            array.bytesStore(store, 0, 20);
            clearInvocations((Object) store);
            assertAll(
                    () -> assertThrows(BufferOverflowException.class, () -> array.setValueAt(1, 17)),
                    () -> assertThrows(BufferOverflowException.class, () -> array.setValueAt(-1, 17)),
                    () -> assertThrows(BufferOverflowException.class, () -> array.setOrderedValueAt(1, 17)),
                    () -> assertThrows(BufferOverflowException.class, () -> array.setOrderedValueAt(-1, 17)),
                    () -> assertThrows(BufferOverflowException.class, () -> array.compareAndSet(1, 0, 17)),
                    () -> assertThrows(BufferOverflowException.class, () -> array.compareAndSet(-1, 0, 17)),
                    () -> assertThrows(BufferOverflowException.class, () -> array.bindValueAt(1, item)),
                    () -> assertThrows(BufferOverflowException.class, () -> array.bindValueAt(-1, item))
            );
            verify(store, never()).writeInt(anyLong(), anyInt());
            verify(store, never()).writeOrderedInt(anyLong(), anyInt());
            verify(store, never()).compareAndSwapInt(anyLong(), anyInt(), anyInt());
        }
    }

    @Test
    void longReadAccessorsRejectOutOfBoundsIndices() {
        BytesStore<?, ?> store = storeWithOneElement();
        try (BinaryLongArrayReference array = new BinaryLongArrayReference()) {
            array.bytesStore(store, 0, 24);
            clearInvocations((Object) store);
            assertAll(
                    () -> assertThrows(BufferUnderflowException.class, () -> array.getValueAt(1)),
                    () -> assertThrows(BufferUnderflowException.class, () -> array.getValueAt(-1)),
                    () -> assertThrows(BufferUnderflowException.class, () -> array.getVolatileValueAt(1)),
                    () -> assertThrows(BufferUnderflowException.class, () -> array.getVolatileValueAt(-1))
            );
            verify(store, never()).readLong(anyLong());
            verify(store, never()).readVolatileLong(anyLong());
        }
    }

    @Test
    void longWriteAccessorsRejectOutOfBoundsIndices() {
        BytesStore<?, ?> store = storeWithOneElement();
        try (BinaryLongArrayReference array = new BinaryLongArrayReference();
             BinaryLongReference item = new BinaryLongReference()) {
            array.bytesStore(store, 0, 24);
            assertAll(
                    () -> assertThrows(BufferOverflowException.class, () -> array.setValueAt(1, 17)),
                    () -> assertThrows(BufferOverflowException.class, () -> array.setValueAt(-1, 17)),
                    () -> assertThrows(BufferOverflowException.class, () -> array.setOrderedValueAt(1, 17)),
                    () -> assertThrows(BufferOverflowException.class, () -> array.setOrderedValueAt(-1, 17)),
                    () -> assertThrows(BufferOverflowException.class, () -> array.compareAndSet(1, 0, 17)),
                    () -> assertThrows(BufferOverflowException.class, () -> array.compareAndSet(-1, 0, 17)),
                    () -> assertThrows(BufferOverflowException.class, () -> array.bindValueAt(1, item)),
                    () -> assertThrows(BufferOverflowException.class, () -> array.bindValueAt(-1, item))
            );
            verify(store, never()).writeLong(anyLong(), anyLong());
            verify(store, never()).writeOrderedLong(anyLong(), anyLong());
            verify(store, never()).compareAndSwapLong(anyLong(), anyLong(), anyLong());
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static BytesStore<?, ?> storeWithOneElement() {
        BytesStore store = mock(BytesStore.class);
        when(store.bytesStore()).thenReturn(store);
        when(store.capacity()).thenReturn(64L);
        when(store.readLong(0)).thenReturn(1L);
        return store;
    }

    @Test
    void lastIntAndLongElementsRemainWritableAlongsideTheFollowingRecord() {
        Bytes<?> bytes = Bytes.allocateElasticOnHeap(128);
        try (BinaryIntArrayReference ints = new BinaryIntArrayReference();
             BinaryLongArrayReference longs = new BinaryLongArrayReference();
             BinaryLongReference l = new BinaryLongReference()) {
            bytes.writeLong(19);
            BinaryIntArrayReference.write(bytes, 2);
            BinaryLongArrayReference.write(bytes, 2);
            bytes.writeLong(41);
            ints.bytesStore(bytes, 8, 24);
            longs.bytesStore(bytes, 32, 32);
            ints.setValueAt(0, 10);
            longs.setValueAt(0, 20);
            ints.setOrderedValueAt(1, 11);
            longs.setOrderedValueAt(1, 21);
            assertTrue(ints.compareAndSet(1, 11, 12));
            assertTrue(longs.compareAndSet(1, 21, 22));
            longs.bindValueAt(1, l);
            assertEquals(12, ints.getValueAt(1));
            assertEquals(22, l.getValue());
            assertEquals(10, ints.getVolatileValueAt(0));
            assertEquals(20, longs.getVolatileValueAt(0));
            assertEquals(19, bytes.readLong(0));
            assertEquals(41, bytes.readLong(64));
            assertEquals(0, bytes.readPosition());
            assertEquals(72, bytes.writePosition());
        } finally {
            bytes.releaseLast();
        }
    }
}
