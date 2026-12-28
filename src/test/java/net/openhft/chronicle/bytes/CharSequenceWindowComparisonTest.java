/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CharSequenceWindowComparisonTest extends BytesTestCommon {
    @Test
    void comparesTwoReadableWindowsWithoutMovingEitherCursor() {
        VanillaBytes<?> left = Bytes.allocateDirect(16);
        Bytes<?> right = Bytes.allocateElasticOnHeap();
        try {
            left.append8bit("AAcaf\u00e9").readSkip(2);
            right.append8bit("Bcaf\u00e9").readSkip(1);
            assertEquals(0, left.compareTo(right));
            assertTrue(left.compareTo("caf") > 0);
            assertTrue(left.compareTo("caf\u00ea") < 0);
            assertTrue(left.compareTo("caf\u00e8") > 0);
            assertEquals(2, left.readPosition());
            assertEquals(1, right.readPosition());
        } finally {
            right.releaseLast();
            left.releaseLast();
        }
    }
}
