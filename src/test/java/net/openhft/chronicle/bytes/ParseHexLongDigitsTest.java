/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ParseHexLongDigitsTest extends BytesTestCommon {

    private static void assertHex(boolean direct, String text, long... expected) {
        Bytes<?> bytes = direct ? Bytes.allocateElasticDirect() : Bytes.allocateElasticOnHeap();
        try {
            bytes.append(text);
            for (long value : expected)
                assertEquals(value, bytes.parseHexLong(), text);
        } finally {
            bytes.releaseLast();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void onlyAToFAreHexLetters(boolean direct) {
        assertHex(direct, "0123456789abcdef", 0x0123456789abcdefL);
        assertHex(direct, "ABCDEF", 0xABCDEFL);
        assertHex(direct, "f F", 0xf, 0xf);
        assertHex(direct, "g", 0);
        assertHex(direct, "1g2", 1, 2);
        assertHex(direct, "fG1", 0xf, 1);
        assertHex(direct, "4g 4G", 4, 0, 4);
    }
}
