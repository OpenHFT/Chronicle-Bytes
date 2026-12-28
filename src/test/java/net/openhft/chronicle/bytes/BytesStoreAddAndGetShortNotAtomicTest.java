/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Regression tests for {@link BytesStore#addAndGetShortNotAtomic(long, short)}, which must store the whole short sum.
 */
public class BytesStoreAddAndGetShortNotAtomicTest extends BytesTestCommon {

    @Test
    public void heapSumAboveByteRange() {
        BytesStore<?, ?> bs = BytesStore.wrap(new byte[6]);
        try {
            assertAddAndGet(bs, (short) 200, (short) 1, (short) 201);
        } finally {
            bs.releaseLast();
        }
    }

    @Test
    public void heapNegativeSumWritesHighByte() {
        BytesStore<?, ?> bs = BytesStore.wrap(new byte[6]);
        try {
            assertAddAndGet(bs, (short) 0, (short) -1, (short) -1);
        } finally {
            bs.releaseLast();
        }
    }

    @Test
    public void shortAdditionBorrowsFromTheHighByte() {
        BytesStore<?, ?> bs = BytesStore.wrap(new byte[6]);
        try {
            assertAddAndGet(bs, (short) 256, (short) -200, (short) 56);
        } finally {
            bs.releaseLast();
        }
    }

    @Test
    public void nativeSumAboveByteRange() {
        BytesStore<?, ?> bs = BytesStore.nativeStoreWithFixedCapacity(8);
        try {
            assertAddAndGet(bs, (short) 127, (short) 1, (short) 128);
            assertAddAndGet(bs, (short) 0, (short) -1, (short) -1);
            assertAddAndGet(bs, Short.MAX_VALUE, (short) 1, Short.MIN_VALUE);
        } finally {
            bs.releaseLast();
        }
    }

    @Test
    public void elasticHeapBytes() {
        Bytes<?> bytes = Bytes.allocateElasticOnHeap(16);
        try {
            assertAddAndGet(bytes, (short) 127, (short) 1, (short) 128);
            assertAddAndGet(bytes, (short) 256, (short) -200, (short) 56);
        } finally {
            bytes.releaseLast();
        }
    }

    private static void assertAddAndGet(BytesStore<?, ?> bs, short initial, short adding, short expected) {
        bs.writeByte(1, (byte) 0x3C);
        bs.writeShort(2, initial);
        bs.writeByte(4, (byte) 0x5A);
        assertEquals(expected, bs.addAndGetShortNotAtomic(2, adding));
        assertEquals(expected, bs.readShort(2));
        assertEquals((byte) 0x3C, bs.readByte(1));
        assertEquals((byte) 0x5A, bs.readByte(4));
    }
}
