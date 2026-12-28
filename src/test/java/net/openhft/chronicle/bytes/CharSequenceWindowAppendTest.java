/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import org.junit.jupiter.api.Test;

import java.nio.BufferUnderflowException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CharSequenceWindowAppendTest extends BytesTestCommon {
    @Test
    void appendsOnlyTheSelectedLatin1Characters() {
        Bytes<?> bytes = Bytes.wrapForRead(new byte[]{'X', 'X', 'a', (byte) 0xe9, 'z'});
        try {
            bytes.readSkip(2);
            StringBuilder out = new StringBuilder("prefix:");
            AppendableUtil.append(out, bytes, 1, 2);
            AppendableUtil.append(out, bytes, 3, 0);
            assertEquals("prefix:\u00e9z", out.toString());
            assertEquals(2, bytes.readPosition());
            assertEquals(5, bytes.readLimit());
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    void rejectsOutsideTheWindowBeforeAppending() {
        Bytes<?> bytes = Bytes.allocateElasticOnHeap(16);
        try {
            bytes.append8bit("XYabcd").readSkip(2);
            bytes.readLimit(5);
            StringBuilder out = new StringBuilder("keep");
            assertThrows(BufferUnderflowException.class, () -> AppendableUtil.append(out, bytes, 2, 2));
            assertThrows(IllegalArgumentException.class, () -> AppendableUtil.append(out, bytes, -1, 1));
            assertThrows(IllegalArgumentException.class, () -> AppendableUtil.append(out, bytes, 1, -1));
            assertThrows(ArithmeticException.class, () -> AppendableUtil.append(out, bytes, Long.MAX_VALUE, 1));
            assertEquals("keep", out.toString());
            assertEquals(2, bytes.readPosition());
            assertEquals(5, bytes.readLimit());
        } finally {
            bytes.releaseLast();
        }
    }
}
