/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class VanillaBytesTest extends BytesTestCommon {

    @Test
    void nativeStoreMatchesAllLatin1Bytes() {
        checkLatin1Comparison(Bytes.allocateElasticDirect());
    }

    @Test
    void heapStoreMatchesAllLatin1Bytes() {
        checkLatin1Comparison(Bytes.allocateElasticOnHeap());
    }

    private static void checkLatin1Comparison(Bytes<?> bytes) {
        try {
            byte[] octets = new byte[256];
            for (int i = 0; i < octets.length; i++)
                octets[i] = (byte) i;
            String text = new String(octets, StandardCharsets.ISO_8859_1);
            bytes.writeByte((byte) 42);
            bytes.write(octets);
            bytes.readSkip(1);
            assertTrue(bytes.isEqual(text));
            assertFalse(bytes.isEqual(text.substring(0, 255) + "A"));
            assertFalse(bytes.isEqual("\u0100" + text.substring(1)));
            assertFalse(bytes.isEqual(text.substring(1)));
            assertFalse(bytes.isEqual(null));
            assertEquals(1, bytes.readPosition());
            assertEquals(257, bytes.writePosition());
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    void testBytesForRead() {
        byte[] byteArr = new byte[128];
        for (int i = 0; i < byteArr.length; i++)
            byteArr[i] = (byte) i;
        Bytes<?> bytes = Bytes.wrapForRead(byteArr);
        bytes.readSkip(8);
        @NotNull Bytes<?> bytes2 = bytes.bytesForRead();
        assertEquals(128 - 8, bytes2.readRemaining());
        assertEquals(8, bytes2.readPosition());
        assertEquals(8, bytes2.readByte(bytes2.start()));
        assertEquals(9, bytes2.readByte(bytes2.start() + 1));
        assertEquals(9, bytes.readByte(9));
        bytes2.writeByte(bytes2.start() + 1, 99);
        assertEquals(99, bytes.readByte(99));

        bytes.releaseLast();
    }
}
