/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes.util;

import net.openhft.chronicle.bytes.BytesTestCommon;
import net.openhft.chronicle.bytes.StopCharTester;
import net.openhft.chronicle.bytes.StopCharTesters;
import net.openhft.chronicle.bytes.StopCharsTester;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertTrue;

class StopTesterResetApiTest extends BytesTestCommon {

    @Test
    void escapingStopCharTesterExposesWorkingResetMethod() throws Exception {
        Method reset = StopCharTester.class.getMethod("reset");
        StopCharTester tester = StopCharTesters.COMMA_STOP.escaping();
        tester.isStopChar('\\');
        reset.invoke(tester);
        assertTrue(tester.isStopChar(','));
    }

    @Test
    void escapingStopCharsTesterExposesWorkingResetMethod() throws Exception {
        Method reset = StopCharsTester.class.getMethod("reset");
        StopCharsTester tester = ((StopCharsTester) (ch, next) -> ch == ',').escaping();
        tester.isStopChar('\\', ',');
        reset.invoke(tester);
        assertTrue(tester.isStopChar(',', 'x'));
    }
}
