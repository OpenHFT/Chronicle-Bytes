/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.function.ToLongFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ParseLongOverflowTest extends BytesTestCommon {

    private static long parse(boolean direct, String text, ToLongFunction<Bytes<?>> parser) {
        Bytes<?> bytes = direct ? Bytes.allocateElasticDirect() : Bytes.allocateElasticOnHeap();
        try {
            bytes.append(text);
            return parser.applyAsLong(bytes);
        } finally {
            bytes.releaseLast();
        }
    }

    private static void assertOverflow(boolean direct, String text, ToLongFunction<Bytes<?>> parser) {
        assertThrows(ArithmeticException.class, () -> parse(direct, text, parser), text);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void parseLongAcceptsTheFullRange(boolean direct) {
        assertEquals(Long.MAX_VALUE, parse(direct, "9223372036854775807", Bytes::parseLong));
        assertEquals(Long.MIN_VALUE, parse(direct, "-9223372036854775808", Bytes::parseLong));
        assertEquals(Long.MAX_VALUE, parse(direct, "0009223372036854775807 ", Bytes::parseLong));
        assertEquals(Long.MAX_VALUE, parse(direct, "9_223_372_036_854_775_807", Bytes::parseLong));
        assertEquals(Long.MAX_VALUE, parse(direct, "0x7FFFFFFFFFFFFFFF", Bytes::parseLong));
        // sixteen hex digits keep their two's complement meaning
        assertEquals(-1L, parse(direct, "0xFFFFFFFFFFFFFFFF", Bytes::parseLong));
        assertEquals(Long.MAX_VALUE, parse(direct, "922337203685477580.7", Bytes::parseLongDecimal));
        assertEquals(Long.MIN_VALUE, parse(direct, "-922337203685477580.8", Bytes::parseLongDecimal));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void parseLongRejectsOverflow(boolean direct) {
        assertOverflow(direct, "9223372036854775808", Bytes::parseLong);
        assertOverflow(direct, "-9223372036854775809", Bytes::parseLong);
        assertOverflow(direct, "18446744073709551617", Bytes::parseLong);
        assertOverflow(direct, "99999999999999999999", Bytes::parseLong);
        assertOverflow(direct, "0x1FFFFFFFFFFFFFFFF", Bytes::parseLong);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void parseLongDecimalRejectsOverflow(boolean direct) {
        assertOverflow(direct, "18446744073709551617", Bytes::parseLongDecimal);
        assertOverflow(direct, "922337203685477580.8", Bytes::parseLongDecimal);
        assertOverflow(direct, "3.14159265358979323846", Bytes::parseLongDecimal);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void parseIntReportsOverflowAsDocumented(boolean direct) {
        assertEquals(Integer.MIN_VALUE, parse(direct, "-2147483648", Bytes::parseInt));
        assertOverflow(direct, "2147483648", Bytes::parseInt);
        assertOverflow(direct, "18446744073709551617", Bytes::parseInt);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void parseLongAtOffsetAcceptsTheFullRange(boolean direct) {
        assertEquals(Long.MAX_VALUE, parse(direct, "9223372036854775807 ", b -> b.parseLong(0L)));
        assertEquals(Long.MIN_VALUE, parse(direct, "-9223372036854775808 ", b -> b.parseLong(0L)));
        assertEquals(Long.MAX_VALUE, parse(direct, "x 0009223372036854775807 ", b -> b.parseLong(2L)));
        assertEquals(Long.MAX_VALUE, parse(direct, "9_223_372_036_854_775_807 ", b -> b.parseLong(0L)));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void parseLongAtOffsetRejectsOverflow(boolean direct) {
        assertOverflow(direct, "9223372036854775808 ", b -> b.parseLong(0L));
        assertOverflow(direct, "-9223372036854775809 ", b -> b.parseLong(0L));
        assertOverflow(direct, "18446744073709551617 ", b -> b.parseLong(0L));
        assertOverflow(direct, "99999999999999999999 ", b -> b.parseLong(0L));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void parseHexLongAcceptsSixteenDigits(boolean direct) {
        assertEquals(Long.MAX_VALUE, parse(direct, "7fffffffffffffff", Bytes::parseHexLong));
        // sixteen hex digits keep their two's complement meaning
        assertEquals(-1L, parse(direct, "ffffffffffffffff", Bytes::parseHexLong));
        assertEquals(-1L, parse(direct, "0000ffff_ffff_ffff_ffff", Bytes::parseHexLong));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void parseHexLongRejectsOverflow(boolean direct) {
        assertOverflow(direct, "1ffffffffffffffff", Bytes::parseHexLong);
        assertOverflow(direct, "10000000000000000", Bytes::parseHexLong);
        assertOverflow(direct, "1FFFFFFFFFFFFFFFF", Bytes::parseHexLong);
    }
}
