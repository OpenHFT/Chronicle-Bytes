/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import org.junit.jupiter.api.Test;
import java.io.Reader;
import static org.junit.jupiter.api.Assertions.*;

class CharacterArraySliceTest {
    @Test
    void rejectsAnOversizedTransferBeforeReadingOrWriting() {
        Bytes<?> bytes = Bytes.wrapForRead(new byte[]{65, 66, 67});
        try {
            char[] target = {'x', 'y', 'z'};
            assertThrows(IndexOutOfBoundsException.class, () -> bytes.read(target, 1, 3));
            assertEquals(0, bytes.readPosition());
            assertArrayEquals(new char[]{'x', 'y', 'z'}, target);
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    void copiesOnlyAvailableInputAndRetainsTheBytesEndOfInputResult() {
        Bytes<?> bytes = Bytes.wrapForRead(new byte[]{(byte) 255});
        try {
            char[] target = {'x', 'y'};
            assertEquals(0, bytes.read(target, 2, 0));
            assertEquals(1, bytes.read(target, 1, 10));
            assertArrayEquals(new char[]{'x', 255}, target);
            assertEquals(-1, bytes.read(target, 2, 0));
            assertEquals(-1, bytes.read(target, 0, 1));
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    void readerCanContinueAfterARejectedTransfer() throws Exception {
        Bytes<?> bytes = Bytes.wrapForRead(new byte[]{65, 66, 67});
        try (Reader reader = bytes.reader()) {
            char[] target = {'x', 'y'};
            assertThrows(IndexOutOfBoundsException.class, () -> reader.read(target, 1, 3));
            assertEquals(2, reader.read(target));
            assertArrayEquals(new char[]{'A', 'B'}, target);
            assertEquals('C', reader.read());
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    void rejectsNegativeArgumentsWithoutChangingThePosition() {
        Bytes<?> bytes = Bytes.wrapForRead(new byte[]{65});
        try {
            char[] target = {'x'};
            assertThrows(IndexOutOfBoundsException.class, () -> bytes.read(target, -1, 1));
            assertThrows(IndexOutOfBoundsException.class, () -> bytes.read(target, 0, -1));
            assertEquals(0, bytes.readPosition());
            assertEquals('x', target[0]);
        } finally {
            bytes.releaseLast();
        }
    }
}
