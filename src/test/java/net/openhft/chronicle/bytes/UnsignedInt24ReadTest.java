/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static org.junit.jupiter.api.Assertions.assertEquals;

class UnsignedInt24ReadTest extends BytesTestCommon {
    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2, 3})
    void absoluteAndSequentialReadsUseAllThreeBytes(int storage) {
        Bytes<?> bytes = allocate(storage);
        try {
            int[][] inputs = {{0x11, 0x22, 0x33}, {0xff, 0, 0x80}, {0, 0, 0}, {0xff, 0xff, 0xff}};
            for (int offset : new int[]{0, 5}) {
                for (int[] input : inputs) {
                    bytes.clear().writeSkip(offset);
                    for (int value : input)
                        bytes.writeUnsignedByte(value);
                    bytes.readPosition(offset);
                    int low = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN
                            ? input[0] | input[1] << 8 : input[0] << 8 | input[1];
                    int expected = low | input[2] << 16;
                    assertEquals(expected, bytes.readUnsignedInt24(offset));
                    assertEquals(offset, bytes.readPosition());
                    assertEquals(offset + 3, bytes.writePosition());
                    assertEquals(expected, bytes.bytesStore().readUnsignedInt24(offset));
                    assertEquals(expected, bytes.readUnsignedInt24());
                    assertEquals(offset + 3, bytes.readPosition());
                }
            }
        } finally {
            bytes.releaseLast();
        }
    }

    private static Bytes<?> allocate(int storage) {
        switch (storage) {
            case 0: return Bytes.allocateElasticOnHeap(32);
            case 1: return Bytes.allocateElasticDirect(32);
            case 2: return Bytes.wrapForWrite(ByteBuffer.allocate(32));
            default: return Bytes.wrapForWrite(ByteBuffer.allocateDirect(32));
        }
    }
}
