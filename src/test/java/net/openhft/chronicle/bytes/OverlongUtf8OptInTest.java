/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import net.openhft.chronicle.core.Jvm;
import net.openhft.chronicle.core.io.IORuntimeException;
import net.openhft.chronicle.core.onoes.ExceptionKey;
import net.openhft.chronicle.core.onoes.LogLevel;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UTFDataFormatException;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class OverlongUtf8OptInTest {

    private static final String PROPERTY = "bytes.utf8.rejectOverlong";

    private static final byte[][] OVERLONG_TWO_BYTE = {
            {(byte) 0xC0, (byte) 0x80}, // overlong U+0000 (Java modified UTF-8 NUL)
            {(byte) 0xC0, (byte) 0xAF}, // overlong U+002F ('/')
            {(byte) 0xC1, (byte) 0xBF}, // overlong U+007F (DEL)
    };
    private static final String[] OVERLONG_TWO_BYTE_DECODED = {"\u0000", "/", "\u007F"};

    private static final byte[][] OVERLONG_THREE_BYTE = {
            {(byte) 0xE0, (byte) 0x80, (byte) 0x80}, // overlong U+0000
            {(byte) 0xE0, (byte) 0x80, (byte) 0xAF}, // overlong U+002F ('/')
            {(byte) 0xE0, (byte) 0x9F, (byte) 0xBF}, // overlong U+07FF
    };
    private static final String[] OVERLONG_THREE_BYTE_DECODED = {"\u0000", "/", "\u07FF"};

    private static final byte[][] OVERLONG_FOUR_BYTE = {
            {(byte) 0xF0, (byte) 0x80, (byte) 0x80, (byte) 0x80}, // overlong U+0000
            {(byte) 0xF0, (byte) 0x80, (byte) 0x8F, (byte) 0xBF}, // overlong U+03FF
            {(byte) 0xF0, (byte) 0x8F, (byte) 0xBF, (byte) 0xBF}, // overlong U+FFFF
    };

    @Test
    void defaultModeRemainsPermissiveForOverlongTwoAndThreeByteReads() throws Exception {
        runChild(null, null, "permissive-no-warn");
    }

    @Test
    void earlyAccessEnablesRejectionAndExplicitOffOverrides() throws Exception {
        runChild(null, "true", "strict-no-warn");
        runChild("false", "true", "permissive-no-warn");
    }

    @Test
    void defaultModeStillRejectsOverlongFourByteSequences() {
        for (byte[] seq : OVERLONG_FOUR_BYTE)
            assertRejectedAllReaders(seq);
    }

    @Test
    void optInRejectsOverlongTwoByteSequences() throws Exception {
        runChild("true", "two-byte");
    }

    @Test
    void optInRejectsOverlongThreeByteSequences() throws Exception {
        runChild("true", "three-byte");
    }

    @Test
    void optInRejectsOverlongFourByteSequences() throws Exception {
        runChild("true", "four-byte");
    }

    @Test
    void optInPreservesCanonicalUtf8() throws Exception {
        runChild("true", "canonical");
    }

    @Test
    void optInAcceptsBooleanVocabularySpellings() throws Exception {
        runChild("on", "strict-no-warn");
        runChild("1", "strict-no-warn");
        runChild("off", "permissive-no-warn");
        runChild("0", "permissive-no-warn");
    }

    @Test
    void malformedPropertySpellingWarnsAndDefaultsToPermissive() throws Exception {
        runChild("maybe", "malformed-warn");
    }

    public static void main(String[] args) throws IOException {
        String mode = args[0];
        Map<ExceptionKey, Integer> exceptions = Jvm.recordExceptions();
        try {
            switch (mode) {
                case "two-byte":
                    for (byte[] seq : OVERLONG_TWO_BYTE)
                        assertRejectedAllReaders(seq);
                    assertNoPropertyWarning(exceptions);
                    break;
                case "three-byte":
                    for (byte[] seq : OVERLONG_THREE_BYTE)
                        assertRejectedAllReaders(seq);
                    assertNoPropertyWarning(exceptions);
                    break;
                case "four-byte":
                    for (byte[] seq : OVERLONG_FOUR_BYTE)
                        assertRejectedAllReaders(seq);
                    assertNoPropertyWarning(exceptions);
                    break;
                case "canonical":
                    for (String s : new String[]{"A\0Z", "\u0080\u00E9\u07FF", "\u0800\u20AC\uFFFF"})
                        assertAcceptedAllReaders(s.getBytes(StandardCharsets.UTF_8), s);
                    assertNoPropertyWarning(exceptions);
                    break;
                case "strict-no-warn":
                    assertRejectedAllReaders(OVERLONG_TWO_BYTE[0]);
                    assertRejectedAllReaders(OVERLONG_THREE_BYTE[0]);
                    assertNoPropertyWarning(exceptions);
                    break;
                case "permissive-no-warn":
                    assertAcceptedAllReaders(OVERLONG_TWO_BYTE[0], OVERLONG_TWO_BYTE_DECODED[0]);
                    assertAcceptedAllReaders(OVERLONG_THREE_BYTE[0], OVERLONG_THREE_BYTE_DECODED[0]);
                    assertNoPropertyWarning(exceptions);
                    break;
                case "malformed-warn":
                    assertAcceptedAllReaders(OVERLONG_TWO_BYTE[0], OVERLONG_TWO_BYTE_DECODED[0]);
                    assertAcceptedAllReaders(OVERLONG_THREE_BYTE[0], OVERLONG_THREE_BYTE_DECODED[0]);
                    boolean warned = exceptions.keySet().stream().anyMatch(key ->
                            key.level == LogLevel.WARN
                                    && key.message != null
                                    && key.message.contains(PROPERTY)
                                    && key.message.contains("maybe"));
                    if (!warned)
                        throw new AssertionError("Expected WARN mentioning " + PROPERTY + "=maybe, got: " + exceptions.keySet());
                    break;
                default:
                    throw new IllegalArgumentException("Unknown mode: " + mode);
            }
        } finally {
            Jvm.resetExceptionHandlers();
        }
    }

    private static void assertNoPropertyWarning(Map<ExceptionKey, Integer> exceptions) {
        boolean warned = exceptions.keySet().stream().anyMatch(key ->
                key.level == LogLevel.WARN
                        && key.message != null
                        && key.message.contains(PROPERTY));
        if (warned)
            throw new AssertionError("Unexpected WARN for " + PROPERTY + ": " + exceptions.keySet());
    }

    private static void runChild(String propertyValue, String mode) throws Exception {
        runChild(propertyValue, null, mode);
    }

    private static void runChild(String propertyValue, String eaValue, String mode) throws Exception {
        String javaBin = new File(new File(System.getProperty("java.home"), "bin"), "java").getAbsolutePath();
        List<String> cmd = new ArrayList<>();
        cmd.add(javaBin);
        for (String arg : ManagementFactory.getRuntimeMXBean().getInputArguments()) {
            if (arg.startsWith("--add-opens") || arg.startsWith("--add-exports"))
                cmd.add(arg);
        }
        cmd.add("-Dchronicle.analytics.disable=true");
        if (eaValue != null)
            cmd.add("-Dchronicle.ea=" + eaValue);
        if (propertyValue != null)
            cmd.add("-D" + PROPERTY + "=" + propertyValue);
        cmd.add("-cp");
        cmd.add(System.getProperty("java.class.path"));
        cmd.add(OverlongUtf8OptInTest.class.getName());
        cmd.add(mode);

        Process process = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        StringBuilder output = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null)
                output.append(line).append('\n');
        }
        assertTrue(process.waitFor(30, TimeUnit.SECONDS), "Child JVM timed out for mode=" + mode);
        assertEquals(0, process.exitValue(), "Child JVM failed for value=" + propertyValue + ", mode=" + mode + ":\n" + output);
    }

    private static void assertAcceptedAllReaders(byte[] raw, String expected) throws IOException {
        for (boolean direct : new boolean[]{false, true}) {
            Bytes<?> bytes = direct ? Bytes.allocateElasticDirect() : Bytes.allocateElasticOnHeap();
            try {
                bytes.writeStopBit(raw.length);
                bytes.write(raw);
                bytes.writeUnsignedByte(42);

                StringBuilder out = new StringBuilder();
                assertEquals(bytes.writePosition() - 1, bytes.readUtf8(0, out));
                assertEquals(expected, out.toString());

                assertTrue(bytes.compareUtf8(0, expected));
                assertEquals(0L, bytes.readPosition());

                assertEquals(expected, bytes.readUtf8());
                assertEquals(42, bytes.readUnsignedByte());

                bytes.readPosition(0);
                out.setLength(0);
                assertTrue(bytes.readUtf8(out));
                assertEquals(expected, out.toString());
                assertEquals(42, bytes.readUnsignedByte());

                // Two-argument StopCharsTester reader (AppendableUtil.readUtf8AndAppend)
                bytes.clear();
                bytes.write(raw);
                bytes.append(",tail");
                out.setLength(0);
                StopCharsTester comma = (ch, next) -> ch == ',';
                bytes.parseUtf8(out, comma);
                assertEquals(expected, out.toString());
                assertEquals('t', bytes.peekUnsignedByte());
            } finally {
                bytes.releaseLast();
            }
        }
    }

    private static void assertRejectedAllReaders(byte[] raw) {
        for (boolean direct : new boolean[]{false, true}) {
            Bytes<?> bytes = direct ? Bytes.allocateElasticDirect() : Bytes.allocateElasticOnHeap();
            try {
                bytes.writeStopBit(raw.length);
                bytes.write(raw);
                bytes.writeUnsignedByte(42);

                assertThrows(UTFDataFormatRuntimeException.class, () -> bytes.readUtf8(0, new StringBuilder()));
                assertThrows(UTFDataFormatRuntimeException.class, () -> bytes.compareUtf8(0, "x"));
                assertEquals(0L, bytes.readPosition());
                assertThrows(UTFDataFormatRuntimeException.class, bytes::readUtf8);

                bytes.readPosition(0);
                assertThrows(UTFDataFormatRuntimeException.class, () -> bytes.readUtf8(new StringBuilder()));

                // Single-argument StopCharTester reader
                bytes.clear();
                bytes.write(raw);
                bytes.append(",tail");
                assertThrows(IORuntimeException.class, () -> bytes.parseUtf8(StopCharTesters.COMMA_STOP));

                // Two-argument StopCharsTester reader (AppendableUtil.readUtf8AndAppend)
                bytes.readPosition(0);
                StopCharsTester comma = (ch, next) -> ch == ',';
                assertThrows(UTFDataFormatException.class, () -> bytes.parseUtf8(new StringBuilder(), comma));
            } finally {
                bytes.releaseLast();
            }
        }
    }
}
