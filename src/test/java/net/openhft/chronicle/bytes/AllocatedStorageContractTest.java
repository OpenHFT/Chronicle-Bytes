/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import org.junit.jupiter.api.Test;
import java.nio.BufferUnderflowException;
import static org.junit.jupiter.api.Assertions.*;

class AllocatedStorageContractTest {
    @Test
    void rangePredicateIncludesAnEmptyRangeAtTheEnd() {
        Bytes<?> bytes = Bytes.allocateElasticOnHeap(32);
        try {
            BytesStore<?, ?> store = bytes.bytesStore();
            long end = store.safeLimit();
            assertTrue(store.inside(end - 8, 8));
            assertTrue(store.inside(end, 0));
            assertFalse(store.inside(end, -1));
            assertFalse(store.inside(end, 1));
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    void rejectedViewLeavesParentOwnershipIntact() {
        BytesStore<?, ?> store = BytesStore.wrap(new byte[32]);
        try {
            int owners = store.refCount();
            assertThrows(BufferUnderflowException.class, () -> new SubBytes<>(store, 8, 7));
            assertEquals(owners, store.refCount());
            Bytes<?> view = new SubBytes<>(store, 8, 32);
            try {
                assertEquals(8, view.start());
                assertEquals(32, view.realCapacity());
                view.writeLong(24, 12345);
                assertEquals(12345, store.readLong(24));
            } finally {
                view.releaseLast();
            }
        } finally {
            store.releaseLast();
        }
    }

    @Test
    void validArraySlicesAndMovesPreserveAdjacentBytes() {
        checkSlices(Bytes.allocateDirect(32));
        checkSlices(Bytes.allocateElasticOnHeap(32));
    }

    private void checkSlices(Bytes<?> bytes) {
        try {
            byte[] input = {9, 11, 12, 13, 14, 9};
            bytes.write(new byte[32]);
            bytes.write(24, input, 1, 4);
            bytes.move(24, 28, 4);
            assertEquals(32, bytes.writePosition());
            byte[] output = {7, 0, 0, 0, 0, 7};
            assertEquals(4, bytes.read(28, output, 1, 4));
            assertArrayEquals(new byte[]{7, 11, 12, 13, 14, 7}, output);
            bytes.zeroOut(29, 31);
            assertEquals(11, bytes.readByte(28));
            assertEquals(0, bytes.readShort(29));
            assertEquals(14, bytes.readByte(31));
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    void utf8AppendFitsExactlyAtTheAllocationEnd() {
        Bytes<?> bytes = Bytes.allocateDirect(16);
        try {
            bytes.writePosition(13);
            bytes.appendUtf8("\u20ac".toCharArray(), 0, 1);
            assertEquals(16, bytes.writePosition());
            assertEquals(0xe2, bytes.readUnsignedByte(13));
            assertEquals(0x82, bytes.readUnsignedByte(14));
            assertEquals(0xac, bytes.readUnsignedByte(15));
        } finally {
            bytes.releaseLast();
        }
    }
}
