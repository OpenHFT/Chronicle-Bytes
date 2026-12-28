/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import net.openhft.chronicle.bytes.internal.BytesInternal;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ParseEmptyNumberTest {
    @Test
    void aFlexibleLongAtEndOfInputDoesNotRequestAByte() {
        Bytes<?> input = mock(Bytes.class);
        when(input.readRemaining()).thenReturn(0L);
        when(input.rawReadByte()).thenThrow(new AssertionError("read requested at end of input"));
        assertEquals(0L, BytesInternal.parseFlexibleLong(input));
        verify(input, never()).rawReadByte();
        verify(input).lastNumberHadDigits(false);
    }

    @Test
    void ordinaryWordsStartingWithNOrIConsumeTheirFirstLetter() {
        for (String word : new String[]{"North", "Index"}) {
            Bytes<?> input = Bytes.from(word + ",17");
            try {
                assertEquals(Double.doubleToRawLongBits(-0.0), Double.doubleToRawLongBits(input.parseDouble()));
                assertFalse(input.lastNumberHadDigits());
                assertEquals(1, input.readPosition());
                input.readSkip(word.length());
                assertEquals(17L, input.parseLong());
            } finally {
                input.releaseLast();
            }
        }
    }

    @Test
    void signedQuantitiesStillConsumeTheirDelimiters() {
        Bytes<?> input = Bytes.from("-5 +6,17");
        try {
            assertEquals(-5L, input.parseFlexibleLong());
            assertEquals(6L, input.parseFlexibleLong());
            assertEquals(17L, input.parseLong());
        } finally {
            input.releaseLast();
        }
    }
}
