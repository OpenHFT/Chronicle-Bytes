/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes.internal;

import net.openhft.chronicle.bytes.Bytes;
import net.openhft.chronicle.bytes.BytesTestCommon;
import net.openhft.chronicle.bytes.StopCharTesters;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class Parse8bitVariantsTest extends BytesTestCommon {

    @Test
    public void growsReusedBuilderBeforeReadingHeapBytes() {
        String text = "more than sixteen characters";
        Bytes<?> input = Bytes.wrapForRead(text.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
        try {
            StringBuilder target = new StringBuilder(1).append('x');
            BytesInternal.parse8bit1(input, target, text.length());
            assertEquals(text, target.toString());
            assertEquals(0, input.readRemaining());
        } finally {
            input.releaseLast();
        }
    }

    @Test
    public void parse8bitIntoStringBuilderAndBytes() {
        Bytes<?> alpha = Bytes.from("alpha");
        Bytes<?> beta = Bytes.from("beta");
        try {
            StringBuilder sb = new StringBuilder();
            BytesInternal.parse8bit(alpha, sb, StopCharTesters.NON_ALPHA_DIGIT);
            assertEquals("alpha", sb.toString());
            Bytes<?> out = Bytes.allocateElasticOnHeap(8);
            try {
                BytesInternal.parse8bit(beta, out, StopCharTesters.NON_ALPHA_DIGIT);
                assertEquals("beta", out.toString());
            } finally {
                out.releaseLast();
            }
        } finally {
            alpha.releaseLast();
            beta.releaseLast();
        }
    }

    @Test
    public void parse8bitIntoReusedUtf16InflatedStringBuilder() {
        Bytes<?> ascii = Bytes.from("latin1Token!");
        Bytes<?> highLatin1 = Bytes.allocateElasticOnHeap(16);
        try {
            highLatin1.writeUnsignedByte(0xC9); // 'É'
            highLatin1.writeUnsignedByte(0xDF); // 'ß'
            highLatin1.writeUnsignedByte(' ');

            // Force StringBuilder internal coder to UTF16 on +CompactStrings JVMs, then clear and reuse
            StringBuilder inflated = new StringBuilder("\u221a\u65e5");
            inflated.setLength(0);

            BytesInternal.parse8bit(ascii, inflated, StopCharTesters.NON_ALPHA_DIGIT);
            assertEquals("latin1Token", inflated.toString());

            BytesInternal.parse8bit(highLatin1, inflated, StopCharTesters.SPACE_STOP);
            assertEquals("\u00C9\u00DF", inflated.toString());
        } finally {
            ascii.releaseLast();
            highLatin1.releaseLast();
        }
    }
}
