/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BooleanFieldPaddingTest {
    @Test
    void commaSeparatedFlagsAcceptHorizontalPadding() {
        Bytes<?> input = Bytes.from(" \ttrue,\t false,");
        try {
            StopCharTester comma = ch -> ch == ',';
            assertEquals(Boolean.TRUE, input.parseBoolean(comma));
            assertEquals(Boolean.FALSE, input.parseBoolean(comma));
            assertEquals(0, input.readRemaining());
        } finally {
            input.releaseLast();
        }
    }

    @Test
    void aPaddingDelimiterStillReportsAnEmptyField() {
        for (String prefix : new String[]{" ", "\t", "\n"}) {
            Bytes<?> input = Bytes.from(prefix + "true,false");
            try {
                assertNull(input.parseBoolean(StopCharTesters.COMMA_SPACE_STOP));
                assertEquals(1, input.readPosition());
                assertEquals(Boolean.TRUE, input.parseBoolean(StopCharTesters.COMMA_SPACE_STOP));
                assertEquals(Boolean.FALSE, input.parseBoolean(StopCharTesters.COMMA_SPACE_STOP));
            } finally {
                input.releaseLast();
            }
        }
    }

    @Test
    void aStatefulDelimiterSeesEachCharacterOnce() {
        Bytes<?> input = Bytes.from(" \ttrue,");
        StringBuilder seen = new StringBuilder();
        try {
            assertEquals(Boolean.TRUE, input.parseBoolean(ch -> {
                seen.append((char) ch);
                return ch == ',';
            }));
            assertEquals(" \ttrue,", seen.toString());
        } finally {
            input.releaseLast();
        }
    }
}
