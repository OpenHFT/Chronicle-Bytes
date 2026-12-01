/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes.algo;

import net.openhft.chronicle.bytes.Bytes;
import net.openhft.chronicle.bytes.BytesStore;
import net.openhft.chronicle.bytes.BytesTestCommon;
import org.junit.jupiter.api.Test;

import java.nio.BufferUnderflowException;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class HeapHashRangeTest extends BytesTestCommon {
    @Test
    void hashDependsOnlyOnRequestedPrefixAtCurrentPosition() {
        byte[] data = new byte[80];
        for (int i = 0; i < data.length; i++)
            data[i] = (byte) (0x80 + i);
        Bytes<?> view = Bytes.wrapForRead(data);
        try {
            view.readPosition(3);
            for (int length = 0; length <= 65; length++) {
                byte[] prefix = Arrays.copyOfRange(data, 3, 3 + length);
                Bytes<?> exact = Bytes.wrapForRead(prefix);
                try {
                    long expected = BytesStoreHash.hash(exact);
                    assertEquals(expected, view.hash(length), "length " + length);
                    assertEquals(expected, BytesStoreHash.hash(view, length), "length " + length);
                    assertEquals(3, view.readPosition());
                } finally {
                    exact.releaseLast();
                }
            }
        } finally {
            view.releaseLast();
        }
    }

    @Test
    void heapRangeEndsAtBackingStoreBoundary() {
        BytesStore<?, ?> store = BytesStore.wrap(new byte[4]);
        try {
            assertEquals(BytesStoreHash.hash(store), store.hash(4));
            assertThrows(BufferUnderflowException.class, () -> store.hash(5));
            assertThrows(BufferUnderflowException.class, () -> BytesStoreHash.hash(store, -1));
        } finally {
            store.releaseLast();
        }
    }

    @Test
    void directFullHashesKeepReleasedOneAndTwoByteValues() {
        Bytes<?> direct = Bytes.allocateElasticDirect(8);
        try {
            direct.writeByte((byte) 0xff);
            assertEquals(0x737e8bc03ecdfa04L, BytesStoreHash.hash(direct));
            direct.writeByte((byte) 0xff);
            assertEquals(0x737e8bc03ecdfa04L, BytesStoreHash.hash(direct));
        } finally {
            direct.releaseLast();
        }
    }
}
