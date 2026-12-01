/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes.ref;

import net.openhft.chronicle.bytes.Bytes;
import net.openhft.chronicle.bytes.BytesTestCommon;
import net.openhft.chronicle.core.Jvm;
import net.openhft.chronicle.core.values.IntValue;
import org.jetbrains.annotations.NotNull;
import org.junit.Assert;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.junit.Assume.assumeFalse;

public class TextIntArrayReferenceTest extends BytesTestCommon {

    @Test
    public void testWriteAndReadArray() {
        assumeFalse(Jvm.maxDirectMemory() == 0);

        Bytes<?> bytes = Bytes.allocateDirect(256);
        long capacity = 5;
        TextIntArrayReference.write(bytes, capacity);
        Assert.assertTrue(bytes.readRemaining() > 0);

        try (TextIntArrayReference ref = new TextIntArrayReference()) {
            ref.bytesStore(bytes, 0, TextIntArrayReference.peakLength(bytes, 0));
            Assert.assertEquals(capacity, ref.getCapacity());

            for (long i = 0; i < capacity; i++) {
                ref.setValueAt(i, (int) i + 1);
                Assert.assertEquals((int) i + 1, ref.getValueAt(i));
            }
        }
        bytes.releaseLast();
    }

    @Test
    public void testPeakLength() {
        assumeFalse(Jvm.maxDirectMemory() == 0);

        Bytes<?> bytes = Bytes.allocateDirect(256);
        long capacity = 10;
        TextIntArrayReference.write(bytes, capacity);
        long length = TextIntArrayReference.peakLength(bytes, 0);
        Assert.assertTrue(length > 0);
        bytes.releaseLast();
    }

    @Test
    public void testSetValueAt() {
        Bytes<?> bytes = Bytes.allocateDirect(256);
        try (TextIntArrayReference ref = new TextIntArrayReference()) {
            TextIntArrayReference.write(bytes, 3);
            ref.bytesStore(bytes, 0, bytes.writePosition());
            ref.setValueAt(0, 123);
            Assert.assertEquals(123, ref.getValueAt(0));
        }
        bytes.releaseLast();
    }

    @Test
    public void testCompareAndSetIndex1() {
        assumeFalse(Jvm.isArm());
        Bytes<?> bytes = Bytes.allocateDirect(256);
        try (TextIntArrayReference ref = new TextIntArrayReference()) {
            TextIntArrayReference.write(bytes, 3);
            ref.bytesStore(bytes, 0, bytes.writePosition());
            int index = 1;
            ref.setValueAt(index, 200);
            boolean result = ref.compareAndSet(index, 200, 250);
            Assert.assertTrue(result);
            Assert.assertEquals(250, ref.getValueAt(index));
            Assert.assertFalse(ref.compareAndSet(index, 200, 300));
            Assert.assertEquals(250, ref.getValueAt(index));
        }
        bytes.releaseLast();
    }

    @Test(expected = UnsupportedOperationException.class)
    public void testBindValueAt() {
        try (TextIntArrayReference ref = new TextIntArrayReference()) {
            IntValue value = null; // Placeholder for actual IntValue implementation
            ref.bindValueAt(0, value);
            fail("Expected to throw UnsupportedOperationException");
        }
    }

    @Test
    public void testIsNotNullAfterBytesStore() {
        Bytes<?> bytes = Bytes.allocateDirect(256);
        try (TextIntArrayReference ref = new TextIntArrayReference()) {
            TextIntArrayReference.write(bytes, 3);
            ref.bytesStore(bytes, 0, bytes.writePosition());
            Assert.assertFalse(ref.isNull());
        }
        bytes.releaseLast();
    }

    @Test
    public void testReset() {
        Bytes<?> bytes = Bytes.allocateDirect(256);
        try (TextIntArrayReference ref = new TextIntArrayReference()) {
            TextIntArrayReference.write(bytes, 3);
            ref.bytesStore(bytes, 0, bytes.writePosition());
            ref.reset();
            Assert.assertTrue(ref.isNull());
        }
        bytes.releaseLast();
    }

    @Test
    public void testMaxSize() {
        Bytes<?> bytes = Bytes.allocateDirect(256);
        try (TextIntArrayReference ref = new TextIntArrayReference()) {
            TextIntArrayReference.write(bytes, 3);
            ref.bytesStore(bytes, 0, bytes.writePosition());
            Assert.assertEquals(bytes.writePosition(), ref.maxSize());
        }
        bytes.releaseLast();
    }

    @SuppressWarnings("rawtypes")
    @Test
    public void getSetValues() {
        assumeFalse(Jvm.maxDirectMemory() == 0);

        int length = 5 * 12 + 70;
        Bytes<?> bytes = Bytes.allocateDirect(length);
        TextIntArrayReference.write(bytes, 5);

        try (@NotNull TextIntArrayReference array = new TextIntArrayReference()) {
            array.bytesStore(bytes, 0, length);

            assertEquals(5, array.getCapacity());
            for (int i = 0; i < 5; i++)
                array.setValueAt(i, i + 1);

            for (int i = 0; i < 5; i++)
                assertEquals(i + 1, array.getValueAt(i));

            @NotNull final String expected = "{ locked: false, capacity: 5         , used: 0000000000, values: [ 0000000001, 0000000002, 0000000003, 0000000004, 0000000005 ] }\n";
//            System.out.println(expected.length());
            assertEquals(expected,
                    bytes.toString());
            bytes.releaseLast();
        }
    }

    @Test
    public void setMaxUsedUpdatesUsedNotFirstValue() {
        Bytes<?> bytes = Bytes.allocateElasticOnHeap(256);
        TextIntArrayReference.write(bytes, 3);
        try (TextIntArrayReference array = new TextIntArrayReference()) {
            array.bytesStore(bytes, 0, TextIntArrayReference.peakLength(bytes, 0));
            array.setValueAt(0, 42);
            array.setMaxUsed(2);

            assertEquals(2, array.getUsed());
            assertEquals(42, array.getValueAt(0));
            assertTrue(bytes.toString(), bytes.toString().contains(", used: 0000000002, "));

            array.setMaxUsed(1);
            assertEquals(2, array.getUsed());
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    public void sizeInBytesMatchesWrittenLength() {
        for (int capacity = 0; capacity <= 4; capacity++) {
            Bytes<?> bytes = Bytes.allocateElasticOnHeap(256);
            try (TextIntArrayReference array = new TextIntArrayReference()) {
                TextIntArrayReference.write(bytes, capacity);
                long length = TextIntArrayReference.peakLength(bytes, 0);
                assertEquals(length, bytes.writePosition());
                assertEquals(length, array.sizeInBytes(capacity));

                array.bytesStore(bytes, 0, array.sizeInBytes(capacity));
                assertEquals(capacity, array.getCapacity());
            } finally {
                bytes.releaseLast();
            }
        }
    }

    @Test
    public void emptyRecordAcceptsLegacyAndFullBindingLengths() {
        Bytes<?> bytes = Bytes.allocateElasticOnHeap(256);
        try (TextIntArrayReference array = new TextIntArrayReference()) {
            TextIntArrayReference.write(bytes, 0);
            long length = bytes.writePosition();
            bytes.writeInt(12345);
            array.bytesStore(bytes, 0, length - 2);
            assertEquals(0, array.getCapacity());
            array.bytesStore(bytes, 0, length);
            assertEquals(0, array.getCapacity());
            assertEquals(12345, bytes.readInt(TextIntArrayReference.peakLength(bytes, 0)));
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    public void indexOutsideCapacityIsRejected() {
        Bytes<?> bytes = Bytes.allocateElasticOnHeap(256);
        TextIntArrayReference.write(bytes, 3);
        bytes.append("TAIL");
        final String before = bytes.toString();
        try (TextIntArrayReference array = new TextIntArrayReference()) {
            array.bytesStore(bytes, 0, TextIntArrayReference.peakLength(bytes, 0));
            array.setValueAt(2, 7);
            assertEquals(7, array.getValueAt(2));
            array.setValueAt(2, 0);

            assertThrows(IndexOutOfBoundsException.class, () -> array.setValueAt(3, 7));
            assertThrows(IndexOutOfBoundsException.class, () -> array.setValueAt(-1, 7));
            assertThrows(IndexOutOfBoundsException.class, () -> array.getValueAt(3));
            assertThrows(IndexOutOfBoundsException.class, () -> array.getValueAt(-1));
            assertThrows(IndexOutOfBoundsException.class, () -> array.setOrderedValueAt(3, 7));
            assertThrows(IndexOutOfBoundsException.class, () -> array.getVolatileValueAt(3));
            assertEquals(before, bytes.toString());
        } finally {
            bytes.releaseLast();
        }
    }

}
