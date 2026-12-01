/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import net.openhft.chronicle.core.Jvm;
import net.openhft.chronicle.core.onoes.ExceptionKey;
import net.openhft.chronicle.core.onoes.LogLevel;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class HexDumpDisplayLimitTest {

    private static final String PROPERTY = "bytes.max-hex-dump-len";

    @Test
    void startupLimitPreservesCharactersAndBinaryData() {
        int limit = Integer.getInteger(PROPERTY, Bytes.MAX_HEAP_CAPACITY);
        assertDisplayForLimit(limit);
    }

    @Test
    void configuredLimitTruncatesAtUtf8CharacterBoundary() throws Exception {
        runChild("11", "truncated");
        runChild("2", "truncated");
    }

    @Test
    void malformedDisplayLimitWarnsAndFallsBackToDefault() throws Exception {
        runChild("not-a-number", "malformed-warn");
        runChild("128k", "malformed-warn");
    }

    public static void main(String[] args) {
        String mode = args[0];
        String raw = System.getProperty(PROPERTY);
        Map<ExceptionKey, Integer> exceptions = Jvm.recordExceptions();
        try {
            switch (mode) {
                case "truncated":
                    int limit = Integer.decode(raw);
                    assertDisplayForLimit(limit);
                    boolean unexpectedWarn = exceptions.keySet().stream().anyMatch(key ->
                            key.level == LogLevel.WARN
                                    && key.message != null
                                    && key.message.contains(PROPERTY));
                    if (unexpectedWarn)
                        throw new AssertionError("Unexpected WARN for valid " + PROPERTY + "=" + raw + ": " + exceptions.keySet());
                    break;
                case "malformed-warn":
                    assertDisplayForLimit(Bytes.MAX_HEAP_CAPACITY);
                    boolean warned = exceptions.keySet().stream().anyMatch(key ->
                            key.level == LogLevel.WARN
                                    && key.message != null
                                    && key.message.contains(PROPERTY)
                                    && key.message.contains(raw));
                    if (!warned)
                        throw new AssertionError("Expected WARN mentioning " + PROPERTY + "=" + raw + ", got: " + exceptions.keySet());
                    break;
                default:
                    throw new IllegalArgumentException("Unknown mode: " + mode);
            }
        } finally {
            Jvm.resetExceptionHandlers();
        }
    }

    private static void runChild(String propertyValue, String mode) throws Exception {
        String javaBin = new File(new File(System.getProperty("java.home"), "bin"), "java").getAbsolutePath();
        List<String> cmd = new ArrayList<>();
        cmd.add(javaBin);
        for (String arg : ManagementFactory.getRuntimeMXBean().getInputArguments()) {
            if (arg.startsWith("--add-opens") || arg.startsWith("--add-exports"))
                cmd.add(arg);
        }
        cmd.add("-Dchronicle.analytics.disable=true");
        cmd.add("-D" + PROPERTY + "=" + propertyValue);
        cmd.add("-cp");
        cmd.add(System.getProperty("java.class.path"));
        cmd.add(HexDumpDisplayLimitTest.class.getName());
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

    private static void assertDisplayForLimit(int limit) {
        HexDumpBytes dump = new HexDumpBytes().numberWrap(1);
        try {
            dump.writeHexDumpDescription("#abé€😀tail");
            dump.writeByte((byte) 97);
            String full = "##abé€😀tail\n61\n";
            String display = dump.toHexString();
            assertEquals(expectedDisplay(full, limit), display);
            assertEquals(display, dump.toHexString());
            assertEquals(97, dump.readUnsignedByte());
        } finally {
            dump.releaseLast();
        }
    }

    private static String expectedDisplay(String full, int limit) {
        if (limit < 0 || full.getBytes(StandardCharsets.UTF_8).length <= limit)
            return full;
        String dots = "...".substring(0, Math.min(3, limit));
        for (int end = full.length(); end > 0; end = full.offsetByCodePoints(end, -1)) {
            String result = full.substring(0, end) + dots;
            if (result.getBytes(StandardCharsets.UTF_8).length <= limit)
                return result;
        }
        return dots;
    }
}
