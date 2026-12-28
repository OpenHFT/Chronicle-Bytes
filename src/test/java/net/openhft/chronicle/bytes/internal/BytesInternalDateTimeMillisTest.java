/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes.internal;

import net.openhft.chronicle.bytes.Bytes;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class BytesInternalDateTimeMillisTest {

    private static String time(long millis) {
        Bytes<?> b = Bytes.allocateElasticOnHeap(32);
        try {
            return b.appendTimeMillis(millis).toString();
        } finally {
            b.releaseLast();
        }
    }

    private static String dates(long... millis) {
        Bytes<?> b = Bytes.allocateElasticOnHeap(64);
        try {
            for (int i = 0; i < millis.length; i++) {
                if (i > 0)
                    b.append(' ');
                b.appendDateMillis(millis[i]);
            }
            return b.toString();
        } finally {
            b.releaseLast();
        }
    }

    @Test
    public void timeOfDayKeepsWorkingForPositiveValues() {
        assertEquals("00:00:00.000", time(0));
        assertEquals("23:59:59.999", time(86_399_999L));
        assertEquals("00:00:00.000", time(86_400_000L));
        assertEquals("03:25:45.678", time(12_345_678L));
    }

    @Test
    public void negativeTimeOfDayWrapsToThePreviousDay() {
        assertEquals("23:59:59.999", time(-1));
        assertEquals("18:58:58.999", time(-18_061_001L));
        assertEquals("00:00:00.001", time(-86_399_999L));
        assertEquals("00:00:00.000", time(-86_400_000L));
        assertEquals("23:59:59.999", time(-86_400_001L));
    }

    @Test
    public void dateCacheDistinguishesTheDayBeforeTheEpoch() {
        assertEquals("19700101 19691231", dates(0, -1));
        assertEquals("19691231 19700101", dates(-1, 0));
        assertEquals("19691231 19700101", dates(-86_399_999L, 0));
        assertEquals("19691230 19691231", dates(-86_400_001L, -86_400_000L));
        assertEquals("19691231 19691231", dates(-86_400_000L, -1));
    }

    @Test
    public void dateUsesGregorianAsciiDigits() {
        assertEquals("20231114", dates(1_700_000_000_000L));
    }
}
