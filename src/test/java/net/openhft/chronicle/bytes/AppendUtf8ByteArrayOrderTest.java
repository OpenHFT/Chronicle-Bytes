/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import org.junit.jupiter.api.Test;

import java.nio.BufferOverflowException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class AppendUtf8ByteArrayOrderTest extends BytesTestCommon {
    @Test
    void copiesOnlyTheRequestedBytesInOrder() {
        copySlices(Bytes.allocateElasticOnHeap());
        copySlices(Bytes.allocateElasticDirect());
    }

    private static void copySlices(Bytes<?> bytes) {
        try {
            byte[] source = "xé€😀z".getBytes(StandardCharsets.UTF_8);
            for (int len : new int[]{0, 1, 2, source.length - 2}) {
                bytes.clear();
                bytes.appendUtf8(source, 1, len);
                assertArrayEquals(Arrays.copyOfRange(source, 1, 1 + len), bytes.toByteArray());
            }
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    void rejectsBadSourceRangesBeforeWriting() {
        Bytes<?> bytes = Bytes.allocateElasticOnHeap();
        byte[] source = {65, 66};
        try {
            bytes.writeByte((byte) 7);
            assertThrows(IllegalArgumentException.class, () -> bytes.appendUtf8(source, -1, 1));
            assertThrows(IllegalArgumentException.class, () -> bytes.appendUtf8(source, 0, -1));
            assertThrows(BufferOverflowException.class, () -> bytes.appendUtf8(source, 1, 2));
            assertArrayEquals(new byte[]{7}, bytes.toByteArray());
        } finally {
            bytes.releaseLast();
        }
    }
}
