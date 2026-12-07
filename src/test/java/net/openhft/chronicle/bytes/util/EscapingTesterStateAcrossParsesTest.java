/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes.util;

import net.openhft.chronicle.bytes.Bytes;
import net.openhft.chronicle.bytes.BytesTestCommon;
import net.openhft.chronicle.bytes.StopCharTester;
import net.openhft.chronicle.bytes.StopCharTesters;
import net.openhft.chronicle.bytes.StopCharsTester;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EscapingTesterStateAcrossParsesTest extends BytesTestCommon {

    private static String parse(String text, StopCharTester tester, boolean utf8) {
        Bytes<?> bytes = Bytes.from(text);
        try {
            return utf8 ? bytes.parseUtf8(tester) : bytes.parse8bit(tester);
        } finally {
            bytes.releaseLast();
        }
    }

    private static String parse(String text, StopCharsTester tester, boolean utf8) {
        Bytes<?> bytes = Bytes.from(text);
        try {
            StringBuilder sb = new StringBuilder();
            if (utf8)
                bytes.parseUtf8(sb, tester);
            else
                bytes.parse8bit(sb, tester);
            return sb.toString();
        } finally {
            bytes.releaseLast();
        }
    }

    private static void checkSingleCharacterReset(boolean utf8) {
        StopCharTester tester = StopCharTesters.COMMA_STOP.escaping();
        assertEquals("abc\\", parse("abc\\", tester, utf8));
        // Continuing the same input retains the pending escape.
        assertEquals(",x", parse(",x,y", tester, utf8));

        assertEquals("abc\\", parse("abc\\", tester, utf8));
        tester.reset();
        tester.reset();
        assertEquals("", parse(",x,y", tester, utf8));
        assertEquals("a\\,b", parse("a\\,b,c", tester, utf8));
    }

    private static void checkTwoCharacterReset(boolean utf8) {
        StopCharsTester tester = ((StopCharsTester) (ch, next) -> ch == ',').escaping();
        assertEquals("abc\\", parse("abc\\", tester, utf8));
        assertEquals(",x", parse(",x,y", tester, utf8));

        assertEquals("abc\\", parse("abc\\", tester, utf8));
        tester.reset();
        tester.reset();
        assertEquals("", parse(",x,y", tester, utf8));
        assertEquals("a\\,b", parse("a\\,b,c", tester, utf8));
    }

    @Test
    void singleCharacterUtf8ResetIsCallerControlled() {
        checkSingleCharacterReset(true);
    }

    @Test
    void singleCharacter8bitResetIsCallerControlled() {
        checkSingleCharacterReset(false);
    }

    @Test
    void twoCharacterUtf8ResetIsCallerControlled() {
        checkTwoCharacterReset(true);
    }

    @Test
    void twoCharacter8bitResetIsCallerControlled() {
        checkTwoCharacterReset(false);
    }

    @Test
    void singleCharacterResetResetsTheDelegateWithoutTestingACharacter() {
        int[] calls = {0, 0};
        StopCharTester delegate = new StopCharTester() {
            @Override
            public boolean isStopChar(int ch) {
                calls[0]++;
                return ch == ',';
            }

            @Override
            public void reset() {
                calls[1]++;
            }
        };
        StopCharTester tester = delegate.escaping().escaping();
        tester.isStopChar('\\');
        tester.reset();
        assertEquals(0, calls[0]);
        assertEquals(1, calls[1]);
        assertTrue(tester.isStopChar(','));
    }

    @Test
    void twoCharacterResetResetsTheDelegateWithoutTestingACharacter() {
        int[] calls = {0, 0};
        StopCharsTester delegate = new StopCharsTester() {
            @Override
            public boolean isStopChar(int ch, int next) {
                calls[0]++;
                return ch == ',';
            }

            @Override
            public void reset() {
                calls[1]++;
            }
        };
        StopCharsTester tester = delegate.escaping().escaping();
        tester.isStopChar('\\', ',');
        tester.reset();
        assertEquals(0, calls[0]);
        assertEquals(1, calls[1]);
        assertTrue(tester.isStopChar(',', 'x'));
    }

    @Test
    void statelessSingleCharacterTesterKeepsItsPredicate() {
        StopCharTester tester = ch -> ch == ',';
        tester.reset();
        assertTrue(tester.isStopChar(','));
        assertFalse(tester.isStopChar('x'));
    }

    @Test
    void statelessTwoCharacterTesterKeepsItsPredicate() {
        StopCharsTester tester = (ch, next) -> ch == ',' && next == 'x';
        tester.reset();
        assertTrue(tester.isStopChar(',', 'x'));
        assertFalse(tester.isStopChar(',', 'y'));
    }
}
