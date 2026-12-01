/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes.ref;

import net.openhft.chronicle.bytes.Bytes;
import net.openhft.chronicle.bytes.BytesMarshallable;
import net.openhft.chronicle.bytes.BytesTestCommon;
import net.openhft.chronicle.bytes.BytesStore;
import net.openhft.chronicle.bytes.NativeBytes;
import net.openhft.chronicle.core.Jvm;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assume.assumeFalse;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class BinaryIntArrayReferenceTest extends BytesTestCommon {
    @Test
    public void finalElementBindsAtItsFourByteWidth() {
        Bytes<?> bytes = Bytes.allocateDirect(32);
        try (BinaryIntArrayReference array = new BinaryIntArrayReference();
             BinaryIntReference value = new BinaryIntReference()) {
            bytes.writeLong(12345);
            BinaryIntArrayReference.write(bytes, 2);
            array.bytesStore(bytes, 8, 24);
            array.setValueAt(0, 17);
            array.bindValueAt(1, value);
            value.setValue(42);
            assertEquals(17, array.getValueAt(0));
            assertEquals(42, array.getValueAt(1));
            assertEquals(12345, bytes.readLong(0));
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    public void usedHeaderReadsTheFullLong() {
        long capacity = (1L << 32) + 17;
        long used = capacity - 1;
        long length = 16 + capacity * Integer.BYTES;
        BytesStore store = mock(BytesStore.class);
        when(store.bytesStore()).thenReturn(store);
        when(store.capacity()).thenReturn(length);
        when(store.readLong(0)).thenReturn(capacity);
        when(store.readVolatileLong(8)).thenReturn(used);
        when(store.readVolatileInt(8)).thenReturn((int) used);
        try (BinaryIntArrayReference array = new BinaryIntArrayReference()) {
            array.bytesStore(store, 0, length);
            assertEquals(capacity, array.getCapacity());
            assertEquals(used, array.getUsed());
        }
    }

    @Test
    public void writerValidatesCapacityBeforeEmittingAHeader() {
        Bytes<?> sink = mock(Bytes.class);
        assertThrows(IllegalArgumentException.class, () -> BinaryIntArrayReference.write(sink, -1));
        assertThrows(IllegalArgumentException.class, () -> BinaryIntArrayReference.lazyWrite(sink, -1));
        verify(sink, never()).writeLong(anyLong());
    }

    @Test
    public void invalidUnboundCapacityPreservesThePreviousSize() {
        try (BinaryIntArrayReference array = new BinaryIntArrayReference(4)) {
            assertThrows(IllegalArgumentException.class, () -> array.capacity(-1));
            assertEquals(4, array.getCapacity());
            assertEquals(16, array.sizeInBytes(0));
        }
    }

    @Test
    public void emptyArrayHeaderCanBeReopened() {
        Bytes<?> bytes = Bytes.allocateDirect(16);
        try (BinaryIntArrayReference array = new BinaryIntArrayReference()) {
            BinaryIntArrayReference.write(bytes, 0);
            array.bytesStore(bytes, 0, 16);
            assertEquals(0, array.getCapacity());
            assertEquals(0, array.getUsed());
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    public void getSetValues() {
        final int length = 128 * 4 + 2 * 8;
        final Bytes<?> bytes = Bytes.allocateDirect(length);
        try {
            BinaryIntArrayReference.write(bytes, 128);

            try (BinaryIntArrayReference array = new BinaryIntArrayReference()) {
                array.bytesStore(bytes, 0, length);

                assertEquals(128, array.getCapacity());
                for (int i = 0; i < 128; i++)
                    array.setValueAt(i, i + 1);

                for (int i = 0; i < 128; i++)
                    assertEquals(i + 1, array.getValueAt(i));
            }
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    public void marshallable() {
        assumeFalse(Jvm.maxDirectMemory() == 0);
        assumeFalse(NativeBytes.areNewGuarded());
        final Bytes<?> bytes = Bytes.allocateElasticDirect(256);
        try {
            final IntArrays la = new IntArrays(4, 8);
            la.writeMarshallable(bytes);

            final String expected =
                    "00000000 04 00 00 00 00 00 00 00  00 00 00 00 00 00 00 00 ········ ········\n" +
                            "00000010 00 00 00 00 00 00 00 00  00 00 00 00 00 00 00 00 ········ ········\n" +
                            "00000020 08 00 00 00 00 00 00 00  00 00 00 00 00 00 00 00 ········ ········\n" +
                            "00000030 00 00 00 00 00 00 00 00  00 00 00 00 00 00 00 00 ········ ········\n" +
                            "00000040 00 00 00 00 00 00 00 00  00 00 00 00 00 00 00 00 ········ ········\n";

            final String actual = bytes.toHexString();

            assertEquals(expected, actual);

            //System.out.println(bytes.toHexString());

            final IntArrays la2 = new IntArrays(0, 0);
            la2.readMarshallable(bytes);
            assertEquals(4, la2.first.getCapacity());
            assertEquals(8, la2.second.getCapacity());
            la.closeAll();
            la2.closeAll();
        } finally {
            bytes.releaseLast();
        }
    }

    private static final class IntArrays implements BytesMarshallable {
        BinaryIntArrayReference first = new BinaryIntArrayReference();
        BinaryIntArrayReference second = new BinaryIntArrayReference();

        IntArrays(int firstLength, int secondLength) {
            first.capacity(firstLength);
            second.capacity(secondLength);
        }

        void closeAll() {
            first.close();
            second.close();
        }
    }
}
