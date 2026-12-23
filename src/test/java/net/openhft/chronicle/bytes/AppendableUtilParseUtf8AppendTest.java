/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import net.openhft.chronicle.bytes.internal.BytesInternal;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * {@link AppendableUtil#parseUtf8(BytesStore, StringBuilder, boolean, int)},
 * {@link BytesUtil#parseUtf8(StreamingDataInput, Appendable, int)}, and both
 * {@link BytesInternal#parseUtf8} length overloads append decoded text to an existing
 * {@link StringBuilder} on direct and heap stores alike.
 */
class AppendableUtilParseUtf8AppendTest extends BytesTestCommon {

    private static final String PREFIX = "XYZW";

    private static Bytes<?> bytes(boolean direct, String text) {
        Bytes<?> bytes = direct ? Bytes.allocateElasticDirect() : Bytes.allocateElasticOnHeap();
        bytes.appendUtf8(text);
        return bytes;
    }

    private static String appendUtilParse(boolean direct, String prefix, String text) {
        Bytes<?> bytes = bytes(direct, text);
        try {
            StringBuilder sb = new StringBuilder(prefix);
            AppendableUtil.parseUtf8(bytes, sb, true, (int) bytes.readRemaining());
            assertEquals(0, bytes.readPosition(), "read position is not moved");
            return sb.toString();
        } finally {
            bytes.releaseLast();
        }
    }

    private static String bytesUtilParse(boolean direct, String prefix, String text) {
        Bytes<?> bytes = bytes(direct, text);
        try {
            StringBuilder sb = new StringBuilder(prefix);
            int length = (int) bytes.readRemaining();
            BytesUtil.parseUtf8(bytes, sb, length);
            assertEquals(length, bytes.readPosition());
            return sb.toString();
        } finally {
            bytes.releaseLast();
        }
    }

    private static String streamingParse(boolean direct, String prefix, String text) {
        Bytes<?> bytes = bytes(direct, text);
        try {
            StringBuilder sb = new StringBuilder(prefix);
            int length = (int) bytes.readRemaining();
            BytesInternal.parseUtf8(bytes, sb, true, length);
            assertEquals(length, bytes.readPosition());
            return sb.toString();
        } finally {
            bytes.releaseLast();
        }
    }

    private static String randomParse(boolean direct, String prefix, String text) {
        Bytes<?> bytes = bytes(direct, text);
        try {
            StringBuilder sb = new StringBuilder(prefix);
            BytesInternal.parseUtf8(bytes.bytesStore(), 0L, sb, true, (int) bytes.readRemaining());
            return sb.toString();
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    void appendableUtilAppendsAsciiOnDirect() {
        assertEquals(PREFIX + "ab", appendUtilParse(true, PREFIX, "ab"));
    }

    @Test
    void appendableUtilAppendsNonAsciiTailOnDirect() {
        assertEquals(PREFIX + "a\u00e9\u20ac", appendUtilParse(true, PREFIX, "a\u00e9\u20ac"));
    }

    @Test
    void appendableUtilPreservesPrefixOnZeroLengthDirect() {
        assertEquals(PREFIX, appendUtilParse(true, PREFIX, ""));
        assertEquals(PREFIX, streamingParse(true, PREFIX, ""));
        assertEquals(PREFIX, randomParse(true, PREFIX, ""));
    }

    @Test
    void appendableUtilAppendsOnHeap() {
        assertEquals(PREFIX + "ab", appendUtilParse(false, PREFIX, "ab"));
        assertEquals(PREFIX + "a\u00e9", appendUtilParse(false, PREFIX, "a\u00e9"));
    }

    @Test
    void appendableUtilGrowsBuilderBeyondItsCapacityOnDirect() {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 300; i++)
            text.append((char) ('a' + i % 26));
        String prefix = text.substring(0, 40);
        assertEquals(prefix + text, appendUtilParse(true, prefix, text.toString()));
    }

    @Test
    void appendableUtilAppendsAfterUtf16PrefixOnDirect() {
        assertEquals("\u0100" + "ab\u00e9", appendUtilParse(true, "\u0100", "ab\u00e9"));
    }

    @Test
    void emptyBuilderIsUnchangedBehaviour() {
        assertEquals("ab\u00e9", appendUtilParse(true, "", "ab\u00e9"));
        assertEquals("ab\u00e9", bytesUtilParse(true, "", "ab\u00e9"));
        assertEquals("ab\u00e9", streamingParse(true, "", "ab\u00e9"));
        assertEquals("ab\u00e9", randomParse(true, "", "ab\u00e9"));
    }

    @Test
    void bytesUtilParseAppendsOnDirect() {
        assertEquals(PREFIX + "ab", bytesUtilParse(true, PREFIX, "ab"));
        assertEquals(PREFIX + "a\u00e9", bytesUtilParse(true, PREFIX, "a\u00e9"));
    }

    @Test
    void streamingParseAppendsOnDirect() {
        assertEquals(PREFIX + "ab", streamingParse(true, PREFIX, "ab"));
        assertEquals(PREFIX + "a\u00e9", streamingParse(true, PREFIX, "a\u00e9"));
    }

    @Test
    void streamingParseAppendsOnHeap() {
        assertEquals(PREFIX + "ab", streamingParse(false, PREFIX, "ab"));
        assertEquals(PREFIX + "a\u00e9", streamingParse(false, PREFIX, "a\u00e9"));
    }

    @Test
    void randomAccessParseAppendsOnDirect() {
        assertEquals(PREFIX + "ab", randomParse(true, PREFIX, "ab"));
        assertEquals(PREFIX + "a\u00e9", randomParse(true, PREFIX, "a\u00e9"));
    }

    @Test
    void clearingReadersContinueToResetBuilderOnDirect() {
        Bytes<?> bytes = bytes(true, "ab\u00e9");
        try {
            StringBuilder sb = new StringBuilder(PREFIX);
            bytes.parseUtf8(sb, true, (int) bytes.readRemaining());
            assertEquals("ab\u00e9", sb.toString());
        } finally {
            bytes.releaseLast();
        }
    }
}
