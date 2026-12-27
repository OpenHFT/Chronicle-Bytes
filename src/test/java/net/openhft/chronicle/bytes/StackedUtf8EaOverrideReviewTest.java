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
import java.io.InputStreamReader;
import java.io.UTFDataFormatException;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StackedUtf8EaOverrideReviewTest {

    private static final String PROP = "bytes.utf8.rejectOverlong";
    private static final byte[] MODIFIED_NUL_PAYLOAD = {'A', (byte) 0xC0, (byte) 0x80, 'Z'};

    public static void main(String[] args) throws Exception {
        String expectation = args[0];
        Map<ExceptionKey, Integer> exceptions = Jvm.recordExceptions();
        try {
            Bytes<?> bytes = Bytes.allocateElasticOnHeap();
            try {
                bytes.writeStopBit(MODIFIED_NUL_PAYLOAD.length);
                bytes.write(MODIFIED_NUL_PAYLOAD);

                if (expectation.startsWith("strict")) {
                    assertThrows(UTFDataFormatRuntimeException.class, () -> bytes.readUtf8(0, new StringBuilder()));
                    assertThrows(UTFDataFormatRuntimeException.class, () -> bytes.compareUtf8(0, "A\0Z"));
                    assertThrows(UTFDataFormatRuntimeException.class, bytes::readUtf8);
                    bytes.clear();
                    bytes.write(MODIFIED_NUL_PAYLOAD).append(",end");
                    StopCharsTester comma = (c, next) -> c == ',';
                    assertThrows(UTFDataFormatException.class, () -> bytes.parseUtf8(new StringBuilder(), comma));
                } else {
                    StringBuilder out = new StringBuilder();
                    bytes.readUtf8(0, out);
                    assertEquals("A\0Z", out.toString());
                    assertTrue(bytes.compareUtf8(0, "A\0Z"));
                    assertEquals("A\0Z", bytes.readUtf8());
                    bytes.clear();
                    bytes.write(MODIFIED_NUL_PAYLOAD).append(",end");
                    out.setLength(0);
                    StopCharsTester comma = (c, next) -> c == ',';
                    bytes.parseUtf8(out, comma);
                    assertEquals("A\0Z", out.toString());
                }

                boolean warned = exceptions.keySet().stream().anyMatch(k ->
                        k.level == LogLevel.WARN && k.message != null && k.message.contains(PROP));
                if (expectation.endsWith("-warn")) {
                    assertTrue(warned, "Expected WARN for malformed property under chronicle.ea=true");
                } else {
                    assertFalse(warned, "Unexpected WARN: " + exceptions.keySet());
                }
            } finally {
                bytes.releaseLast();
            }
        } finally {
            Jvm.resetExceptionHandlers();
        }
    }

    @Test
    void explicitFalseVocabularyAndMalformedPropertyBehaveConsistentlyUnderEarlyAccess() throws Exception {
        for (String falseSpelling : new String[]{"false", "FALSE", "off", "0", "no", "n", "f"}) {
            runChild(falseSpelling, "true", "permissive");
        }
        runChild("maybe", "true", "strict-warn");
        runChild(null, "false", "permissive");
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void compareUtf8MatchesReadMultiByteUtf8TenByteStopBitReadBound() {
        Bytes<?> raw = Bytes.allocateElasticOnHeap(32);
        try {
            for (int i = 0; i < 10; i++)
                raw.writeByte((byte) 0x80);
            raw.writeByte((byte) 0x01);

            AtomicInteger eleventhReads = new AtomicInteger();
            SubBytes tracked = new SubBytes(raw.bytesStore(), raw.start(), raw.writePosition()) {
                @Override
                public byte readByte(long offset) {
                    if (offset >= 10)
                        eleventhReads.incrementAndGet();
                    return super.readByte(offset);
                }
            };
            tracked.readLimit(raw.writePosition());
            try {
                assertThrows(IORuntimeException.class, () -> tracked.readUtf8(0, new StringBuilder()));
                assertEquals(0, eleventhReads.get(), "readUtf8 must not read an 11th stop-bit byte");

                assertThrows(IORuntimeException.class, () -> tracked.compareUtf8(0, "x"));
                assertEquals(0, eleventhReads.get(), "compareUtf8 read past the 10th stop-bit byte into offset 10");
            } finally {
                tracked.releaseLast();
            }
        } finally {
            raw.releaseLast();
        }
    }

    private static void runChild(String propVal, String eaVal, String expectation) throws Exception {
        String javaBin = new File(new File(System.getProperty("java.home"), "bin"), "java").getAbsolutePath();
        List<String> cmd = new ArrayList<>();
        cmd.add(javaBin);
        for (String arg : ManagementFactory.getRuntimeMXBean().getInputArguments()) {
            if (arg.startsWith("--add-opens") || arg.startsWith("--add-exports"))
                cmd.add(arg);
        }
        cmd.add("-Dchronicle.analytics.disable=true");
        if (eaVal != null)
            cmd.add("-Dchronicle.ea=" + eaVal);
        if (propVal != null)
            cmd.add("-D" + PROP + "=" + propVal);
        cmd.add("-cp");
        cmd.add(System.getProperty("java.class.path"));
        cmd.add(StackedUtf8EaOverrideReviewTest.class.getName());
        cmd.add(expectation);

        ProcessBuilder pb = new ProcessBuilder(cmd).redirectErrorStream(true);
        pb.environment().remove("JAVA_TOOL_OPTIONS");
        pb.environment().remove("JDK_JAVA_OPTIONS");
        pb.environment().remove("_JAVA_OPTIONS");
        Process p = pb.start();
        StringBuilder out = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null)
                out.append(line).append('\n');
        }
        assertTrue(p.waitFor(30, TimeUnit.SECONDS));
        assertEquals(0, p.exitValue(), "Child failed (" + propVal + ", ea=" + eaVal + "):\n" + out);
    }
}
