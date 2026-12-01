/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

class EightBitWriterParityTest {
    private static final String TEXT = "A\u00e9\u00ff\u0100\u20ac\ud83d\ude00";
    private static final String SLICE = "x" + TEXT + "y";
    private static final int[] EXPECTED = {'A', 0xe9, 0xff, '?', '?', '?', '?'};
    private static final int CHUNK = 65536;

    @TempDir
    Path directory;

    @Test void elasticHeap() { check(Bytes.allocateElasticOnHeap(), 0); }
    @Test void wrappedHeap() { check(Bytes.wrapForWrite(new byte[64]), 1); }
    @Test void elasticDirect() { check(Bytes.allocateElasticDirect(), 2); }
    @Test void uncheckedHeap() { check(Bytes.wrapForWrite(new byte[64]).unchecked(true), 3); }
    @Test void uncheckedDirect() { check(Bytes.allocateDirect(64).unchecked(true), 4); }

    @Test void chunkedMapped() throws IOException {
        check(MappedBytes.mappedBytes(directory.resolve("chunked").toFile(), CHUNK), 0, CHUNK - 2, CHUNK + 9);
    }

    @Test void singleMapped() throws IOException {
        check(MappedBytes.singleMappedBytes(directory.resolve("single").toFile(), CHUNK * 2L), 0, CHUNK - 2);
    }

    private static void check(Bytes<?> bytes, int... offsets) {
        try {
            for (int offset : offsets) {
                checkWrite(bytes, offset, false, b -> b.append8bit(TEXT));
                checkWrite(bytes, offset, false, b -> b.append8bit((CharSequence) TEXT));
                checkWrite(bytes, offset, false, b -> b.append8bit(new StringBuilder(TEXT)));
                checkWrite(bytes, offset, false, b -> b.append8bit(SLICE, 1, 1 + TEXT.length()));
                checkWrite(bytes, offset, false, b -> b.append8bit(new StringBuilder(SLICE), 1, 1 + TEXT.length()));
                checkWrite(bytes, offset, true, b -> b.write8bit(TEXT));
                checkWrite(bytes, offset, true, b -> b.write8bit((CharSequence) TEXT));
                checkWrite(bytes, offset, true, b -> b.write8bit(new StringBuilder(TEXT)));
                checkWrite(bytes, offset, true, b -> b.write8bit(SLICE, 1, TEXT.length()));
                checkWrite(bytes, offset, true, b -> b.write8bit((CharSequence) SLICE, 1, TEXT.length()));
                checkWrite(bytes, offset, true, b -> b.write8bit(new StringBuilder(SLICE), 1, TEXT.length()));

                bytes.clear();
                // Make the entire range readable before exercising the absolute-position overload.
                bytes.writePosition(offset + 1 + TEXT.length());
                assertEquals(bytes.writePosition(), bytes.write8bit(offset, SLICE, 1, TEXT.length()));
                assertContents(bytes, offset, true);
                bytes.clear();
                bytes.write8bit((String) null);
                bytes.write8bit((CharSequence) null);
                bytes.write8bit("");
                assertNull(bytes.read8bit());
                assertNull(bytes.read8bit());
                assertEquals("", bytes.read8bit());
            }
        } finally {
            bytes.releaseLast();
        }
    }

    private static void checkWrite(Bytes<?> bytes, int offset, boolean prefixed, Consumer<Bytes<?>> write) {
        bytes.clear();
        bytes.writePosition(offset);
        write.accept(bytes);
        assertEquals(offset + (prefixed ? 1 : 0) + EXPECTED.length, bytes.writePosition());
        assertContents(bytes, offset, prefixed);
    }

    private static void assertContents(Bytes<?> bytes, int offset, boolean prefixed) {
        if (prefixed)
            assertEquals(EXPECTED.length, bytes.readUnsignedByte(offset++));
        for (int value : EXPECTED)
            assertEquals(value, bytes.readUnsignedByte(offset++));
    }
}
