/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringReader;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class HexDumpTextCaptureTest {
    @Test
    void oneCharacterReadsPreserveExactTextAndSupplementaryCharacters() {
        String source = "61 # café 😀\n62 # b\n";
        checkReader(new StringReader(source) {
            @Override
            public int read(char[] chars, int offset, int length) throws IOException {
                return super.read(chars, offset, Math.min(1, length));
            }
        }, source);
    }

    @Test
    void ordinaryReaderAddsNoStaleCharacters() {
        String source = "61 # café\n62 # second\n";
        checkReader(new StringReader(source), source);
    }

    private static void checkReader(StringReader reader, String source) {
        HexDumpBytes dump = HexDumpBytes.fromText(reader);
        try {
            assertEquals(source + "\n", dump.toHexString());
            assertEquals(97, dump.readUnsignedByte());
            assertEquals(98, dump.readUnsignedByte());
        } finally {
            dump.releaseLast();
        }
    }

    @Test
    void headerAndInlineDescriptionsKeepTheirUtf8AndAlignment() {
        HexDumpBytes dump = new HexDumpBytes().numberWrap(1);
        try {
            dump.writeHexDumpDescription("#café 😀");
            dump.writeHexDumpDescription("café 😀");
            dump.writeByte((byte) 97);
            assertEquals("##café 😀\n61 # café 😀\n", dump.toHexString());
        } finally {
            dump.releaseLast();
        }
    }

    @Test
    void largeAsciiDumpRetainsItsCompleteDisplay() {
        char[] chars = new char[140 * 1024];
        Arrays.fill(chars, 'a');
        String description = "#" + new String(chars) + "end";
        HexDumpBytes dump = new HexDumpBytes();
        try {
            dump.writeHexDumpDescription(description);
            String display = dump.toHexString();
            assertEquals(description.length() + 2, display.length());
            assertEquals("#" + description + "\n", display);
        } finally {
            dump.releaseLast();
        }
    }
}
