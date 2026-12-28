/*
 * Copyright 2013-2026 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes.util;

import net.openhft.chronicle.bytes.Bytes;
import net.openhft.chronicle.core.io.IORuntimeException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CompressionOutputLimitTest {

    @Test
    void gzipAndLzwDecompressionEnforceMaxOutputBytesAndRestoreWritePosition() {
        byte[] payload = new byte[4096];
        Arrays.fill(payload, (byte) 'A');

        for (Compression algo : new Compression[]{Compressions.GZIP, Compressions.LZW}) {
            byte[] compressed = algo.compress(payload);
            assertArrayEquals(payload, algo.uncompress(compressed, payload.length));
            assertThrows(IORuntimeException.class, () -> algo.uncompress(compressed, 512L));

            Bytes<?> src = Bytes.wrapForRead(compressed);
            Bytes<?> dst = Bytes.allocateElasticOnHeap(128);
            try {
                dst.append("hdr:");
                long savedPos = dst.writePosition();
                assertThrows(IORuntimeException.class, () -> algo.uncompress(src, dst, 512L));
                assertEquals(savedPos, dst.writePosition());
                assertEquals("hdr:", dst.toString());
            } finally {
                src.releaseLast();
                dst.releaseLast();
            }
        }
    }

    @Test
    void binaryCompressionAlsoHonoursMaxOutputBytes() {
        byte[] raw = "0123456789ABCDEF".getBytes(StandardCharsets.US_ASCII);
        Bytes<?> src = Bytes.wrapForRead(raw);
        Bytes<?> dst = Bytes.allocateElasticOnHeap(64);
        try {
            assertThrows(IORuntimeException.class, () -> Compressions.Binary.uncompress(src, dst, 8L));
            assertEquals(0L, dst.writePosition());
            Compression.uncompress("binary", src, dst, 32L);
            assertEquals("0123456789ABCDEF", dst.toString());
        } finally {
            src.releaseLast();
            dst.releaseLast();
        }
    }
}
