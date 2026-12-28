/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class UncheckedUtf8CursorTest extends BytesTestCommon {
    @Test
    void heapCursorFollowsMixedWidthCharacters() {
        checkCursor(Bytes.wrapForWrite(new byte[64]).unchecked(true));
    }

    /**
     * Non-regression control: UncheckedNativeBytes already updated its cursor
     * independently of UncheckedBytes.
     */
    @Test
    void nativeCursorRemainsUnaffectedControl() {
        checkCursor(Bytes.allocateDirect(64).unchecked(true));
    }

    private static void checkCursor(Bytes<?> bytes) {
        try {
            for (String text : new String[]{"abéz", "éab", "µ€a", "abc"}) {
                bytes.clear();
                bytes.writeByte((byte) 7);
                bytes.appendUtf8(("x" + text + "x").toCharArray(), 1, text.length());
                assertEquals(1 + text.getBytes(StandardCharsets.UTF_8).length, bytes.writePosition());
                bytes.writeByte((byte) 8);
                assertArrayEquals(("" + text + "").getBytes(StandardCharsets.UTF_8), bytes.toByteArray());
            }
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    void uncheckedHeapStringRoundTripsWithTheFollowingValue() {
        Bytes<?> bytes = Bytes.wrapForWrite(new byte[64]).unchecked(true);
        try {
            bytes.writeUtf8("abé€z");
            bytes.writeByte((byte) 99);
            assertEquals("abé€z", bytes.readUtf8());
            assertEquals(99, bytes.readUnsignedByte());
        } finally {
            bytes.releaseLast();
        }
    }
}
