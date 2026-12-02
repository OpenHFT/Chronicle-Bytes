/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NumericFieldCursorTest {
    @Test
    void integerAndDiscardedFractionExposeTheirRespectiveTerminators() {
        for (char closer : new char[]{']', '}'}) {
            Bytes<?> input = Bytes.from("12" + closer + "13,14.5" + closer + "17");
            try {
                assertEquals(12, input.parseLong());
                assertEquals(closer, input.readUnsignedByte());
                assertEquals(13, input.parseLong());
                assertEquals(14, input.parseLong());
                assertEquals(17, input.parseLong());
            } finally {
                input.releaseLast();
            }
        }
    }

    @Test
    void absoluteDecimalAndStreamedHexUseDifferentPrefixesAndCursors() {
        Bytes<?> input = Bytes.from(" 0x10 ff");
        try {
            assertEquals(0L, input.parseLong(1));
            assertEquals(0, input.readPosition());
            assertEquals(16, input.parseLong());
            assertEquals(0xff, input.parseHexLong());
            input.readPosition(0);
            input.lastNumberHadDigits(false);
            assertEquals(0, input.parseHexLong());
            assertEquals(1, input.readPosition());
            assertEquals(0, input.parseHexLong());
            assertEquals(3, input.readPosition());
            assertFalse(input.lastNumberHadDigits());
        } finally {
            input.releaseLast();
        }
    }
}
