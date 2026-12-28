/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import net.openhft.chronicle.bytes.util.UTF8StringInterner;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class Utf8SupplementaryReadTest {
    @Test
    void mixedLengthPrefixedTextKeepsTheFollowingByte() {
        String text = "caf\u00e9 " + new String(Character.toChars(0x10000)) + new String(Character.toChars(0x10ffff));
        byte[] utf8 = text.getBytes(StandardCharsets.UTF_8);
        for (boolean direct : new boolean[]{false, true}) {
            Bytes<?> bytes = direct ? Bytes.allocateElasticDirect() : Bytes.allocateElasticOnHeap();
            try {
                bytes.writeByte((byte) 42);
                long start = bytes.writePosition();
                bytes.writeStopBit(utf8.length);
                long payload = bytes.writePosition();
                bytes.write(utf8);
                long end = bytes.writePosition();
                bytes.writeByte((byte) 'z');
                StringBuilder out = new StringBuilder("previous value");
                assertEquals(end, bytes.readUtf8(start, out));
                assertEquals(text, out.toString());
                assertTrue(bytes.compareUtf8(start, text));
                assertEquals(0, bytes.readPosition());
                bytes.readPosition(start);
                assertEquals(text, bytes.readUtf8());
                assertEquals('z', bytes.readUnsignedByte());
                bytes.readPosition(start);
                assertTrue(bytes.readUtf8(out));
                assertEquals(text, out.toString());
                assertEquals(end, bytes.readPosition());
                Bytes<?> destination = Bytes.allocateElasticOnHeap();
                try {
                    bytes.readPosition(start);
                    assertTrue(bytes.readUtf8(destination));
                    assertArrayEquals(utf8, destination.toByteArray());
                    assertEquals(text, destination.toUtf8String());
                    assertEquals(end, bytes.readPosition());
                } finally {
                    destination.releaseLast();
                }
                bytes.readPosition(payload);
                assertEquals(text, new UTF8StringInterner(128).intern(bytes, utf8.length));
                assertEquals(payload, bytes.readPosition());
                assertEquals('z', bytes.readUnsignedByte(end));
            } finally {
                bytes.releaseLast();
            }
        }
    }

    @Test
    void oldThreeByteSurrogatePairRemainsReadable() {
        Bytes<?> bytes = Bytes.allocateElasticOnHeap();
        try {
            bytes.writeStopBit(6);
            bytes.write(new byte[]{(byte) 0xed, (byte) 0xa0, (byte) 0xbd, (byte) 0xed, (byte) 0xb8, (byte) 0x80});
            assertEquals("\ud83d\ude00", bytes.readUtf8());
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    void malformedFourByteSequencesAreRejected() {
        int[][] malformed = {{0xf5, 0x80, 0x80, 0x80}, {0xf0, 0x80, 0x80, 0x80}, {0xf0, 0x8f, 0xbf, 0xbf},
                {0xf4, 0x90, 0x80, 0x80}, {0xf0, 0x41, 0x80, 0x80}, {0xf0, 0x90, 0x41, 0x80},
                {0xf0, 0x90, 0x80, 0x41}, {0xf0, 0x90, 0x80}};
        for (int[] sequence : malformed) {
            Bytes<?> bytes = Bytes.allocateElasticOnHeap();
            try {
                bytes.writeStopBit(sequence.length);
                for (int b : sequence)
                    bytes.writeUnsignedByte(b);
                bytes.writeByte((byte) 'z');
                StringBuilder out = new StringBuilder();
                assertThrows(UTFDataFormatRuntimeException.class, () -> bytes.readUtf8(0, out));
                assertEquals(0, bytes.readPosition());
                assertThrows(UTFDataFormatRuntimeException.class, bytes::readUtf8);
                assertEquals('z', bytes.readUnsignedByte(1 + sequence.length));
            } finally {
                bytes.releaseLast();
            }
        }
    }

    @Test
    void impossibleDeclaredLengthLeavesRandomAccessCursorUntouched() {
        Bytes<?> bytes = Bytes.allocateElasticOnHeap();
        try {
            bytes.writeByte((byte) 'a');
            bytes.writeStopBit(Long.MAX_VALUE);
            assertThrows(java.nio.BufferUnderflowException.class, () -> bytes.compareUtf8(1, "a"));
            assertEquals(0, bytes.readPosition());
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    void readsAnEscapedSupplementaryCharacterBeforeADelimiter() {
        for (boolean direct : new boolean[] {false, true}) {
            Bytes<?> bytes = direct ? Bytes.allocateElasticDirect() : Bytes.allocateElasticOnHeap();
            try {
                String face = "\uD83D\uDE00";
                bytes.write(("\\" + face + ",tail").getBytes(StandardCharsets.UTF_8));
                assertEquals("\\" + face, bytes.parseUtf8(((StopCharTester) c -> c == ',').escaping()));
                assertEquals('t', bytes.peekUnsignedByte());
                bytes.readPosition(0);
                StringBuilder result = new StringBuilder();
                bytes.parseUtf8(result, ((StopCharsTester) (c, next) -> c == ',').escaping());
                assertEquals("\\" + face, result.toString());
                assertEquals('t', bytes.peekUnsignedByte());
            } finally {
                bytes.releaseLast();
            }
        }
    }

    @Test
    void comparesLengthPrefixedTextWithoutReadingTheNextField() {
        Bytes<?> bytes = Bytes.allocateElasticOnHeap();
        try {
            String value = "x\u00e9\uD83D\uDE00";
            byte[] utf8 = value.getBytes(StandardCharsets.UTF_8);
            bytes.writeStopBit(utf8.length);
            bytes.write(utf8);
            bytes.writeByte((byte) 'z');
            assertTrue(bytes.compareUtf8(0, value));
            assertFalse(bytes.compareUtf8(0, value + "z"));
            assertEquals(0L, bytes.readPosition());
        } finally {
            bytes.releaseLast();
        }
    }
}
