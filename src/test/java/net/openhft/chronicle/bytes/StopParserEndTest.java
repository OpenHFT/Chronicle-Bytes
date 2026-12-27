/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

class StopParserEndTest extends BytesTestCommon {
    @Test
    void emptyHeapAndDirectInputNeverCallsAStopTester() {
        checkEmpty(Bytes.allocateElasticOnHeap());
        checkEmpty(Bytes.allocateDirect(16));
    }

    private static void checkEmpty(Bytes<?> source) {
        Bytes<?> output = Bytes.allocateElasticOnHeap();
        try {
            StringBuilder chars = new StringBuilder();
            StopCharTester one = c -> fail("unexpected character " + c);
            StopCharsTester two = (c, next) -> fail("unexpected character pair " + c + ", " + next);
            source.parse8bit(chars, one);
            source.parse8bit(chars, two);
            source.parseUtf8(chars, one);
            source.parseUtf8(chars, two);
            source.parse8bit(output, two);
            assertEquals("", chars.toString());
            assertEquals(0, output.writePosition());
            assertEquals(0, source.readPosition());
        } finally {
            output.releaseLast();
            source.releaseLast();
        }
    }

    @Test
    void lastCharacterReportsEndAsLookahead() {
        Bytes<?> source = Bytes.from("x");
        Bytes<?> output = Bytes.allocateElasticOnHeap();
        try {
            List<Integer> seen = new ArrayList<>();
            source.parse8bit(output, (c, next) -> {
                seen.add(c);
                seen.add(next);
                return false;
            });
            assertEquals(Arrays.asList((int) 'x', -1), seen);
            assertEquals("x", output.toString());
            assertEquals(0, source.readRemaining());
        } finally {
            output.releaseLast();
            source.releaseLast();
        }
    }

    @Test
    void trailingStopIsConsumed() {
        Bytes<?> source = Bytes.from("ab,");
        Bytes<?> output = Bytes.allocateElasticOnHeap();
        try {
            source.parse8bit(output, (c, next) -> c == ',');
            assertEquals("ab", output.toString());
            assertEquals(0, source.readRemaining());
        } finally {
            output.releaseLast();
            source.releaseLast();
        }
    }

    @Test
    void bytesDestinationKeepsExistingContent() {
        Bytes<?> source = Bytes.from("ab,c");
        Bytes<?> output = Bytes.allocateElasticOnHeap();
        try {
            output.append("prefix");
            source.parse8bit(output, (c, next) -> c == ',');
            assertEquals("prefixab", output.toString());
            assertEquals('c', source.readUnsignedByte());
        } finally {
            output.releaseLast();
            source.releaseLast();
        }
    }
}
