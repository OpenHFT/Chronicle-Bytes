/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import net.openhft.chronicle.core.io.IORuntimeException;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

class DecimalTokenPolicyTest extends BytesTestCommon {
    private static final List<Consumer<Bytes<?>>> READERS = Arrays.asList(
            Bytes::parseLong, Bytes::parseLongDecimal, Bytes::parseFlexibleLong, Bytes::parseDouble, Bytes::parseFloat);

    @Test
    void defaultModePreservesLegacyPersistedDecimalCases() {
        if (Boolean.getBoolean("bytes.strictDecimalTokens"))
            return;
        assertLegacyFlexibleLong("1..0", 1L);
        assertLegacyFlexibleLong("1.0.0", 1L);
        assertLegacyFlexibleLong("10.0.0e1", 100L);
        assertLegacyFlexibleLong("10000.0.0e-3", 10L);

        Bytes<?> zeroDots = Bytes.from(" 0..");
        try {
            assertEquals(0L, zeroDots.parseLong());
            assertTrue(zeroDots.lastNumberHadDigits());
        } finally {
            zeroDots.releaseLast();
        }
        assertValidNumbersInBothModes();
    }

    @Test
    void strictModeRejectsMalformedDecimalTokensWithIORuntimeException() throws Exception {
        if (Boolean.getBoolean("bytes.strictDecimalTokens")) {
            verifyStrictMode();
            return;
        }
        String javaBin = new File(System.getProperty("java.home"), "bin/java").getAbsolutePath();
        ProcessBuilder pb = new ProcessBuilder(
                javaBin,
                "-Xmx256m",
                "-Dbytes.strictDecimalTokens=true",
                "-cp", System.getProperty("java.class.path"),
                DecimalTokenPolicyTest.class.getName());
        pb.redirectErrorStream(true);
        Process process = pb.start();
        StringBuilder output = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null)
                output.append(line).append('\n');
        }
        int exit = process.waitFor();
        assertEquals(0, exit, "Strict-mode verification failed:\n" + output);
    }

    public static void main(String[] args) {
        if (!Boolean.getBoolean("bytes.strictDecimalTokens"))
            throw new AssertionError("Expected -Dbytes.strictDecimalTokens=true");
        verifyStrictMode();
    }

    private static void verifyStrictMode() {
        assertValidNumbersInBothModes();

        // 1. Interior signs and repeated decimal points across all 5 streaming readers
        for (Consumer<Bytes<?>> read : READERS) {
            for (String token : new String[]{"12-3", "12+3", "1.2.3", "1.2-3", "1..0", "1.0.0", "0.."}) {
                Bytes<?> input = Bytes.from(token + ",17");
                try {
                    assertThrows(IORuntimeException.class, () -> read.accept(input), token);
                    assertEquals(',', input.readUnsignedByte(), token);
                    assertEquals(17, input.parseLong(), token);
                } finally {
                    input.releaseLast();
                }
            }
        }

        // 2. Scientific-notation repeated decimal points (legacy Bytes fuzz cases)
        for (String token : new String[]{"10.0.0e1", "10000.0.0e-3"}) {
            Bytes<?> input = Bytes.from(token + ",17");
            try {
                assertThrows(IORuntimeException.class, input::parseFlexibleLong, token);
                assertEquals(',', input.readUnsignedByte(), token);
                assertEquals(17, input.parseLong(), token);
            } finally {
                input.releaseLast();
            }
        }

        // 3. Positional parseLong(long) preserves cursor and respects readLimit() bounds
        for (String token : new String[]{"12-3", "12+3", "1.2.3", "1.2-3", "0.."}) {
            Bytes<?> input = Bytes.from("x " + token + ",17");
            try {
                assertThrows(IORuntimeException.class, () -> input.parseLong(2), token);
                assertEquals(0, input.readPosition(), token);
                assertEquals(17, input.parseLong(3 + token.length()), token);
            } finally {
                input.releaseLast();
            }
        }
        // EOF boundary cases for positional parseLong(long)
        for (String eofBad : new String[]{"0..", "1.2."}) {
            Bytes<?> input = Bytes.from(eofBad);
            try {
                assertThrows(IORuntimeException.class, () -> input.parseLong(0), eofBad);
                assertEquals(0, input.readPosition(), eofBad);
            } finally {
                input.releaseLast();
            }
        }
        Bytes<?> eofGood = Bytes.from("1.2-");
        try {
            assertEquals(1L, eofGood.parseLong(0));
            assertEquals(0, eofGood.readPosition());
        } finally {
            eofGood.releaseLast();
        }

        // 4. Exponent sign placement, interior exponent signs, and duplicate exponent signs (1e--3 etc.)
        for (Consumer<Bytes<?>> reader : Arrays.<Consumer<Bytes<?>>>asList(
                in -> assertEquals(10000L, in.parseFlexibleLong()),
                in -> assertEquals(10000.0, in.parseDouble()),
                in -> assertEquals(10000f, in.parseFloat()))) {
            Bytes<?> input = Bytes.from("100e2-,17");
            try {
                reader.accept(input);
                assertEquals(',', input.readUnsignedByte());
                assertEquals(17, input.parseLong());
            } finally {
                input.releaseLast();
            }
        }
        Bytes<?> expSigns = Bytes.from("100e-2,100E+2,100e  -2,");
        try {
            assertEquals(1, expSigns.parseFlexibleLong());
            assertEquals(10000.0, expSigns.parseDouble());
            assertEquals(100.0, expSigns.parseDouble());
            assertEquals(2, expSigns.parseLong());
        } finally {
            expSigns.releaseLast();
        }
        for (String badExp : new String[]{"1e2-3,17", "1e0+3,17", "1e--3,17", "1e+-3,17", "1e-+3,17", "1e++3,17", "1e--,17", "1e2.3.4,17"}) {
            for (Consumer<Bytes<?>> reader : Arrays.<Consumer<Bytes<?>>>asList(
                    Bytes::parseDouble, Bytes::parseFloat, Bytes::parseFlexibleLong)) {
                Bytes<?> input = Bytes.from(badExp);
                try {
                    assertThrows(IORuntimeException.class, () -> reader.accept(input), badExp);
                    assertEquals(',', input.readUnsignedByte(), badExp);
                    assertEquals(17, input.parseLong(), badExp);
                } finally {
                    input.releaseLast();
                }
            }
        }

        // 5. Consistent lastNumberHadDigits / lastDecimalPlaces metadata update on error across all readers
        for (Consumer<Bytes<?>> reader : READERS) {
            Bytes<?> input = Bytes.from("x,12-3,17");
            try {
                input.parseLong(); // consumes 'x' and sets lastNumberHadDigits = false
                assertFalse(input.lastNumberHadDigits());
                assertEquals(',', input.readUnsignedByte());
                assertThrows(IORuntimeException.class, () -> reader.accept(input));
                assertTrue(input.lastNumberHadDigits(), "lastNumberHadDigits must reflect digits seen before error");
                assertEquals(',', input.readUnsignedByte());
                assertEquals(17, input.parseLong());
            } finally {
                input.releaseLast();
            }
        }
    }

    private static void assertLegacyFlexibleLong(String text, long expected) {
        Bytes<?> input = Bytes.from(text + ' ');
        try {
            assertEquals(expected, input.parseFlexibleLong(), text);
        } finally {
            input.releaseLast();
        }
    }

    private static void assertValidNumbersInBothModes() {
        Bytes<?> input = Bytes.from("-12,+14,-1.25,3.50,19,0e-");
        try {
            assertEquals(-12, input.parseLong());
            assertEquals(14, input.parseLong());
            assertEquals(-1.25, input.parseDouble());
            assertEquals(350, input.parseLongDecimal());
            assertEquals(2, input.lastDecimalPlaces());
            assertEquals(19, input.parseLong());
            assertEquals(0L, input.parseFlexibleLong());
        } finally {
            input.releaseLast();
        }
    }
}
