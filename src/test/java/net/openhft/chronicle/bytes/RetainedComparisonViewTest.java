/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import net.openhft.chronicle.core.io.ClosedIllegalStateException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RetainedComparisonViewTest extends BytesTestCommon {
    @Test
    void closingOneViewEndsItsStringComparison() {
        Bytes<?> owner = Bytes.allocateDirect(32);
        try {
            owner.append8bit("LDN-01234");
            Bytes<?> view = owner.bytesForRead();
            assertTrue(view.isEqual("LDN-01234"));
            view.releaseLast();
            assertThrows(ClosedIllegalStateException.class, () -> view.isEqual("LDN-01234"));
            assertTrue(owner.isEqual("LDN-01234"));
        } finally {
            owner.releaseLast();
        }
    }

    @Test
    void byteComparisonRequiresTwoOpenViews() {
        Bytes<?> owner = Bytes.allocateDirect(32);
        try {
            owner.append8bit("LDN-01234");
            Bytes<?> view = owner.bytesForRead();
            assertTrue(owner.equalBytes(view, 9));
            view.releaseLast();
            assertThrows(ClosedIllegalStateException.class, () -> owner.equalBytes(view, 9));
            assertThrows(ClosedIllegalStateException.class, () -> view.equalBytes(owner, 9));
            assertEquals(0, owner.readPosition());
        } finally {
            owner.releaseLast();
        }
    }
}
