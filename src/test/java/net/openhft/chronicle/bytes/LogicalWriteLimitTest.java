/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import org.junit.jupiter.api.Test;
import java.nio.BufferOverflowException;
import static org.junit.jupiter.api.Assertions.*;

class LogicalWriteLimitTest {
    @Test
    void moveRespectsTheLogicalLimitInsideAllocatedHeapStorage() {
        Bytes<?> bytes = Bytes.allocateElasticOnHeap(32);
        try {
            bytes.write(new byte[]{11, 12, 13, 14, 15, 16, 17, 18});
            bytes.writeLimit(8);
            bytes.move(0, 4, 4);
            assertEquals(14, bytes.readByte(7));
            assertThrows(BufferOverflowException.class, () -> bytes.move(0, 6, 4));
            assertEquals(13, bytes.readByte(6));
            assertEquals(14, bytes.readByte(7));
            assertEquals(0, bytes.bytesStore().readByte(8));
            assertEquals(8, bytes.writePosition());
        } finally {
            bytes.releaseLast();
        }
    }
}
