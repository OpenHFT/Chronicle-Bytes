/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import net.openhft.chronicle.bytes.algo.OptimisedBytesStoreHash;
import net.openhft.chronicle.bytes.algo.VanillaBytesStoreHash;
import net.openhft.chronicle.bytes.algo.BytesStoreHash;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PartialLongZeroPaddingTest extends BytesTestCommon {
    @Test
    void fullHashesKeepTheHeapAndDefaultNativeGoldenValues() {
        assertFullHash(4, (byte) 0xff, 0x737e8bc03ecdfa04L);
        assertFullHash(12, (byte) 0xff, 0xf8f22757556ab0d7L);
        assertFullHash(4, (byte) 0x80, 0x167fd3b100dc9672L);
        assertFullHash(12, (byte) 0x80, 0x0cf53f4ec57cef03L);
    }

    private static void assertFullHash(int length, byte value, long expected) {
        byte[] data = new byte[length];
        Arrays.fill(data, value);
        Bytes<?> heap = Bytes.wrapForRead(data);
        BytesStore<?, ?> nativeStore = BytesStore.nativeStoreWithFixedCapacity(length);
        try {
            nativeStore.write(0, data, 0, length);
            assertEquals(expected, VanillaBytesStoreHash.INSTANCE.applyAsLong(heap));
            assertEquals(expected, BytesStoreHash.hash(nativeStore));
            assertEquals(expected, OptimisedBytesStoreHash.INSTANCE.applyAsLong(nativeStore));
            assertEquals(expected, VanillaBytesStoreHash.INSTANCE.applyAsLong(nativeStore));
        } finally {
            nativeStore.releaseLast();
            heap.releaseLast();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void zeroPadsEveryPartialWidthAndPreservesAbsoluteCursor(boolean direct) {
        Bytes<?> bytes = direct ? Bytes.allocateElasticDirect(32) : Bytes.allocateElasticOnHeap(32);
        try {
            for (int width = 0; width <= 8; width++) {
                bytes.clear().writeSkip(3);
                for (int i = 0; i < width; i++) bytes.writeByte((byte) 0xff);
                bytes.readPosition(3);
                long expected = width == 8 ? -1L : (1L << (width * 8)) - 1;
                assertEquals(expected, bytes.readIncompleteLong(3), "absolute width " + width);
                assertEquals(3, bytes.readPosition());
                assertEquals(expected, bytes.readIncompleteLong(), "streaming width " + width);
                assertEquals(3 + width, bytes.readPosition());
            }
            bytes.clear().writeSkip(3).writeInt(0x89abcdef).readPosition(3);
            assertEquals(0x89abcdefL, bytes.readIncompleteLong(3));
            assertEquals(0x89abcdefL, bytes.readIncompleteLong());
        } finally {
            bytes.releaseLast();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void storeAndViewAgreeOnFourHighBitBytes(boolean direct) {
        BytesStore<?, ?> store = direct ? BytesStore.nativeStoreWithFixedCapacity(7) : BytesStore.wrap(new byte[7]);
        try {
            store.writeInt(3, 0x89abcdef);
            assertEquals(0x89abcdefL, store.readIncompleteLong(3));
        } finally {
            store.releaseLast();
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {4, 12, 20, 28, 36, 44, 52, 60})
    void publicReaderFixDoesNotChangeSignedHashTail(int length) {
        byte[] content = new byte[length];
        Arrays.fill(content, (byte) 0xff);
        Bytes<?> heap = Bytes.wrapForRead(content);
        Bytes<?> direct = Bytes.allocateElasticDirect(length);
        try {
            direct.write(content);
            assertEquals(OptimisedBytesStoreHash.INSTANCE.applyAsLong(direct),
                    VanillaBytesStoreHash.INSTANCE.applyAsLong(heap));
        } finally {
            direct.releaseLast();
            heap.releaseLast();
        }
    }
}
