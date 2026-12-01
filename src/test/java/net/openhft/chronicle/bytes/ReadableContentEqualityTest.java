/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ReadableContentEqualityTest {
    @Test
    void directOperandsRespectBothReadableLimits() {
        Bytes<?> left = Bytes.allocateDirect(16);
        Bytes<?> right = Bytes.allocateDirect(16);
        try {
            left.append("abcdefghijklmnop");
            right.append("abcdefghijklmnop");
            right.readLimit(7);
            assertTrue(left.equalBytes(right, 7));
            assertTrue(right.equalBytes(left, 7));
            for (int length : new int[]{8, 11}) {
                assertFalse(left.equalBytes(right, length));
                assertFalse(right.equalBytes(left, length));
            }
            assertEquals(0, left.readPosition());
            assertEquals(0, right.readPosition());
        } finally {
            left.releaseLast();
            right.releaseLast();
        }
    }

    @Test
    void equalPrefixesAndDifferentLengthsAcrossStoreTypes() {
        for (boolean direct : new boolean[] {false, true}) {
            Bytes<?> longer = direct ? Bytes.allocateElasticDirect() : Bytes.allocateElasticOnHeap();
            Bytes<?> shorter = Bytes.allocateElasticOnHeap();
            try {
                longer.append("abcdefghij");
                shorter.append("abcdefgh");
                assertTrue(shorter.equalBytes(longer, 8));
                assertTrue(longer.equalBytes(shorter, 8));
                assertFalse(shorter.contentEquals(longer));
                assertFalse(longer.contentEquals(shorter));
                assertEquals(0L, shorter.readPosition());
                assertEquals(0L, longer.readPosition());
            } finally {
                shorter.releaseLast();
                longer.releaseLast();
            }
        }
    }

    @Test
    void twoHeapViewsCompareOnlyTheirReadableText() {
        Bytes<?> text = Bytes.allocateElasticOnHeap();
        Bytes<?> prefix = Bytes.allocateElasticOnHeap();
        try {
            text.append("abcdefghij");
            prefix.append("abcdefghij");
            prefix.readLimit(4);
            assertTrue(prefix.equalBytes(text, 4));
            assertFalse(prefix.equalBytes(text, 8));
            assertFalse(text.equalBytes(prefix, 8));
        } finally {
            prefix.releaseLast();
            text.releaseLast();
        }
    }
}
