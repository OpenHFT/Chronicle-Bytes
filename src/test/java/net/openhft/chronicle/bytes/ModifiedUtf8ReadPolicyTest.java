/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import net.openhft.chronicle.bytes.internal.BytesInternal;
import net.openhft.chronicle.core.Jvm;
import net.openhft.chronicle.core.io.IORuntimeException;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UTFDataFormatException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class ModifiedUtf8ReadPolicyTest {

    @Test
    void javaModifiedNulOnHeap() throws IOException {
        checkJavaModifiedNul(Bytes.allocateElasticOnHeap());
    }

    @Test
    void javaModifiedNulInDirectMemory() throws IOException {
        checkJavaModifiedNul(Bytes.allocateElasticDirect());
    }

    private static void checkJavaModifiedNul(Bytes<?> bytes) throws IOException {
        try {
            String text = "A\0Z";
            writeFrame(bytes, modifiedUtf8(text));
            if (BytesInternal.REJECT_OVERLONG_UTF8) {
                StringBuilder out = new StringBuilder();
                assertThrows(IORuntimeException.class, () -> bytes.readUtf8(0, out));
                assertThrows(IORuntimeException.class, () -> bytes.compareUtf8(0, text));
                assertEquals(0L, bytes.readPosition());
                assertThrows(IORuntimeException.class, bytes::readUtf8);
                bytes.readPosition(0);
                assertThrows(IORuntimeException.class, () -> bytes.readUtf8(out));
            } else {
                assertFrame(bytes, text);
            }
        } finally {
            bytes.releaseLast();
        }
    }

    private static byte[] modifiedUtf8(String text) throws IOException {
        ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(encoded)) {
            out.writeUTF(text);
        }
        byte[] frame = encoded.toByteArray();
        return Arrays.copyOfRange(frame, 2, frame.length);
    }

    @Test
    void delimitedReadersPreserveTheirRespectiveDefaults() throws IOException {
        String text = "A\0Z";
        for (boolean direct : new boolean[]{false, true}) {
            Bytes<?> bytes = direct ? Bytes.allocateElasticDirect() : Bytes.allocateElasticOnHeap();
            try {
                bytes.write(modifiedUtf8(text));
                bytes.append(",next");
                assertThrows(IORuntimeException.class, () -> bytes.parseUtf8(StopCharTesters.COMMA_STOP));
                bytes.readPosition(0);
                StringBuilder out = new StringBuilder();
                StopCharsTester comma = (current, next) -> current == ',';
                if (BytesInternal.REJECT_OVERLONG_UTF8) {
                    assertThrows(UTFDataFormatException.class, () -> bytes.parseUtf8(out, comma));
                } else {
                    bytes.parseUtf8(out, comma);
                    assertEquals(text, out.toString());
                    assertEquals('n', bytes.peekUnsignedByte());
                }
            } finally {
                bytes.releaseLast();
            }
        }
    }

    @Test
    void rejectOverlongPropertyFallsBackToChronicleEa() {
        String key = "bytes.utf8.rejectOverlong";
        String prevKey = System.clearProperty(key);
        String prevEa = System.clearProperty("chronicle.ea");
        try {
            assertFalse(Jvm.getBoolean(key, Jvm.getBoolean("chronicle.ea")));
            System.setProperty("chronicle.ea", "true");
            assertTrue(Jvm.getBoolean(key, Jvm.getBoolean("chronicle.ea")));
            System.setProperty(key, "false");
            assertFalse(Jvm.getBoolean(key, Jvm.getBoolean("chronicle.ea")));
        } finally {
            if (prevKey == null) System.clearProperty(key); else System.setProperty(key, prevKey);
            if (prevEa == null) System.clearProperty("chronicle.ea"); else System.setProperty("chronicle.ea", prevEa);
        }
    }

    @Test
    void standardUtf8RoundTripsInBothModes() {
        String text = "A\0\u00e9\ud83d\ude00Z";
        for (boolean direct : new boolean[]{false, true}) {
            Bytes<?> bytes = direct ? Bytes.allocateElasticDirect() : Bytes.allocateElasticOnHeap();
            try {
                writeFrame(bytes, text.getBytes(StandardCharsets.UTF_8));
                assertFrame(bytes, text);
            } finally {
                bytes.releaseLast();
            }
        }
    }

    @Test
    void negativeComparisonLengthsRetainTheirReleasedMeaning() {
        for (boolean direct : new boolean[]{false, true}) {
            Bytes<?> bytes = direct ? Bytes.allocateElasticDirect() : Bytes.allocateElasticOnHeap();
            try {
                for (long length : new long[]{-1, -2, -300}) {
                    bytes.clear();
                    bytes.writeByte((byte) 'x');
                    bytes.writeStopBit(length);
                    bytes.writeByte((byte) 'z');
                    assertEquals(length == -1, bytes.compareUtf8(1, null));
                    assertFalse(bytes.compareUtf8(1, ""));
                    assertFalse(bytes.compareUtf8(1, "z"));
                    assertEquals(0L, bytes.readPosition());
                    assertEquals('z', bytes.readUnsignedByte(bytes.writePosition() - 1));
                }
            } finally {
                bytes.releaseLast();
            }
        }
    }

    @Test
    void twoArgumentDelimiterReceivesCodePointAndRawLookahead() {
        for (boolean direct : new boolean[]{false, true}) {
            Bytes<?> bytes = direct ? Bytes.allocateElasticDirect() : Bytes.allocateElasticOnHeap();
            try {
                bytes.write("\ud83d\ude00\u00e9".getBytes(StandardCharsets.UTF_8));
                StringBuilder value = new StringBuilder();
                int[] calls = {0};
                bytes.parseUtf8(value, (current, next) -> {
                    if (calls[0]++ == 0) {
                        assertEquals(0x1f600, current);
                        assertEquals(0xc3, next);
                    } else {
                        assertEquals(0xe9, current);
                        assertEquals(-1, next);
                    }
                    return false;
                });
                assertEquals(2, calls[0]);
                assertEquals("\ud83d\ude00\u00e9", value.toString());
                assertEquals(0L, bytes.readRemaining());
            } finally {
                bytes.releaseLast();
            }
        }
    }

    private static void writeFrame(Bytes<?> bytes, byte[] utf) {
        bytes.writeStopBit(utf.length);
        bytes.write(utf);
        bytes.writeUnsignedByte(42);
    }

    private static void assertFrame(Bytes<?> bytes, String text) {
        StringBuilder dest = new StringBuilder();
        assertEquals(bytes.writePosition() - 1, bytes.readUtf8(0, dest));
        assertEquals(text, dest.toString());
        assertTrue(bytes.compareUtf8(0, text));
        assertEquals(0L, bytes.readPosition());
        assertEquals(text, bytes.readUtf8());
        assertEquals(42, bytes.readUnsignedByte());
        bytes.readPosition(0);
        assertTrue(bytes.readUtf8(dest));
        assertEquals(text, dest.toString());
        assertEquals(42, bytes.readUnsignedByte());
    }
}
