/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import net.openhft.chronicle.core.OS;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.BufferOverflowException;
import java.nio.BufferUnderflowException;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class ReadWindowChangeTest extends BytesTestCommon {
    @Test
    void heapRejectsIndividualLimitChanges() {
        Bytes<?> bytes = Bytes.allocateElasticOnHeap();
        try {
            exerciseLimitChanges(bytes);
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    void mappedStoresRejectIndividualLimitChanges(@TempDir Path directory) throws Exception {
        for (boolean single : new boolean[]{true, false}) {
            try (MappedBytes bytes = single
                    ? MappedBytes.singleMappedBytes(directory.resolve("one").toFile(), OS.SAFE_PAGE_SIZE)
                    : MappedBytes.mappedBytes(directory.resolve("many").toFile(), OS.SAFE_PAGE_SIZE)) {
                exerciseLimitChanges(bytes);
            }
        }
    }

    private static void exerciseLimitChanges(Bytes<?> bytes) {
        bytes.writeLong(17);
        bytes.readPosition(5);
        long originalLimit = bytes.writeLimit();
        assertThrows(BufferUnderflowException.class, () -> bytes.readLimit(4));
        assertEquals(5, bytes.readPosition());
        assertEquals(8, bytes.writePosition());
        assertThrows(BufferOverflowException.class, () -> bytes.writeLimit(6));
        assertEquals(5, bytes.readPosition());
        assertEquals(8, bytes.writePosition());
        assertEquals(originalLimit, bytes.writeLimit());

        bytes.readPositionRemaining(1, 2);
        assertEquals(1, bytes.readPosition());
        assertEquals(3, bytes.readLimit());
        bytes.writePositionRemaining(1, 1);
        assertEquals(1, bytes.writePosition());
        assertEquals(2, bytes.writeLimit());
        bytes.writeLimit(originalLimit);
    }

    @Test
    void rejectedSubwindowKeepsBothCursors() {
        BytesStore<?, ?> store = BytesStore.wrap(new byte[16]);
        Bytes<?> slice = new SubBytes<>(store, 3, 12);
        try {
            slice.readPosition(5);
            assertThrows(BufferUnderflowException.class, () -> slice.readPositionRemaining(2, 5));
            assertEquals(5, slice.readPosition());
            assertEquals(12, slice.readLimit());
            assertThrows(BufferUnderflowException.class, () -> slice.readPositionRemaining(5, Long.MAX_VALUE));
            assertEquals(5, slice.readPosition());
            assertEquals(12, slice.readLimit());
            slice.readPositionRemaining(3, 4);
            assertEquals(7, slice.readLimit());
        } finally {
            slice.releaseLast();
            store.releaseLast();
        }
    }

    @Test
    void rejectedNegativeLengthKeepsMappedWindow(@TempDir Path directory) throws Exception {
        for (boolean single : new boolean[]{true, false}) {
            try (MappedBytes bytes = single
                    ? MappedBytes.singleMappedBytes(directory.resolve("single").toFile(), OS.SAFE_PAGE_SIZE)
                    : MappedBytes.mappedBytes(directory.resolve("chunked").toFile(), OS.SAFE_PAGE_SIZE)) {
                bytes.writeLong(17L);
                bytes.readPosition(2);
                assertThrows(BufferUnderflowException.class, () -> bytes.readPositionRemaining(4, -1));
                assertEquals(2, bytes.readPosition());
                assertEquals(8, bytes.readLimit());
                bytes.readPositionRemaining(4, 0);
                assertEquals(0, bytes.readRemaining());
            }
        }
    }
}
