/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import net.openhft.chronicle.core.OS;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.BufferUnderflowException;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class CheckedRewindTest extends BytesTestCommon {
    @Test
    void strictRewindPreservesANonzeroWindow() {
        BytesStore<?, ?> store = BytesStore.wrap(new byte[12]);
        Bytes<?> slice = new SubBytes<>(store, 3, 9);
        try {
            slice.readPosition(5);
            assertThrows(BufferUnderflowException.class, () -> slice.readSkip(-3));
            assertEquals(5, slice.readPosition());
            assertEquals(9, slice.readLimit());
            slice.readSkip(-2);
            assertEquals(3, slice.readPosition());
        } finally {
            slice.releaseLast();
            store.releaseLast();
        }
    }

    @Test
    void lenientRewindStopsAtTheWindowStart() {
        BytesStore<?, ?> store = BytesStore.wrap(new byte[12]);
        Bytes<?> slice = new SubBytes<>(store, 3, 9);
        try {
            slice.lenient(true);
            slice.readPosition(5);
            slice.readSkip(-3);
            assertEquals(3, slice.readPosition());
            slice.readSkip(10);
            assertEquals(9, slice.readPosition());
        } finally {
            slice.releaseLast();
            store.releaseLast();
        }
    }

    @Test
    void legalRewindsRetainTheSameMappedRecord(@TempDir Path dir) throws Exception {
        for (boolean single : new boolean[]{true, false}) {
            try (MappedBytes bytes = single
                    ? MappedBytes.singleMappedBytes(dir.resolve("single").toFile(), OS.SAFE_PAGE_SIZE)
                    : MappedBytes.mappedBytes(dir.resolve("chunked").toFile(), OS.SAFE_PAGE_SIZE)) {
                bytes.writeInt(17);
                assertEquals(17, bytes.readInt());
                bytes.readSkip(-Integer.BYTES);
                assertEquals(17, bytes.readInt());
            }
        }
    }
}
