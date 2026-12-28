/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import org.junit.jupiter.api.Test;
import java.io.File;
import java.nio.BufferUnderflowException;
import java.nio.file.Files;
import static org.junit.jupiter.api.Assertions.*;

public class MappedIntReadLimitTest {
    @Test
    public void honoursTheLogicalWindowInsideAnAllocatedPage() throws Exception {
        File file = File.createTempFile("mapped-window", ".dat");
        try (MappedBytes bytes = MappedBytes.singleMappedBytes(file, 65536)) {
            bytes.writeInt(17);
            assertEquals(17, bytes.peekVolatileInt());
            bytes.readLimit(3);
            assertThrows(BufferUnderflowException.class, bytes::peekVolatileInt);
            assertEquals(0, bytes.readPosition());
        } finally {
            Files.deleteIfExists(file.toPath());
        }
    }
}
