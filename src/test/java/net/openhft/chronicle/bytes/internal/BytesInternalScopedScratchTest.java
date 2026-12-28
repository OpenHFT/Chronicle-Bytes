/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes.internal;

import net.openhft.chronicle.bytes.Bytes;
import net.openhft.chronicle.bytes.BytesTestCommon;
import net.openhft.chronicle.core.scoped.ScopedResource;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class BytesInternalScopedScratchTest extends BytesTestCommon {

    @Test
    public void acquireBytesScopedSupportsRoundTripAndResetsAfterGrowth() {
        try (ScopedResource<Bytes<?>> scoped = BytesInternal.acquireBytesScoped()) {
            Bytes<?> scratch = scoped.get();
            assertNotNull(scratch);
            scratch.writeUtf8("chronicle-scoped-scratch");
            assertEquals("chronicle-scoped-scratch", scratch.readUtf8());

            // Grow well past 64 KiB so on-heap fallback shrink-back path is exercised cleanly
            byte[] large = new byte[80 * 1024];
            for (int i = 0; i < large.length; i++) {
                large[i] = (byte) (i & 0x7F);
            }
            scratch.clear();
            scratch.write(large);
            assertTrue(scratch.readRemaining() == large.length);
        }

        try (ScopedResource<Bytes<?>> scopedAgain = BytesInternal.acquireBytesScoped()) {
            Bytes<?> scratchAgain = scopedAgain.get();
            assertEquals(0L, scratchAgain.readPosition());
            assertEquals(0L, scratchAgain.writePosition());
            if (!scratchAgain.isDirectMemory()) {
                assertTrue(scratchAgain.realCapacity() <= 64 * 1024);
            }
        }
    }
}
