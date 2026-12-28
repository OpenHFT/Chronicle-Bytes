/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import net.openhft.chronicle.core.time.SetTimeProvider;
import org.junit.Test;

import static org.junit.Assert.assertTrue;

/**
 * Reproducer & contract documentation for JIRA-105 / Chronicle-Bytes PR #720:
 *
 * <p>Calling {@code uniqueIdForNanos} (and {@code uniqueIdForMicros}) with a timestamp earlier than
 * the last issued ID advances the generated ID past {@code LAST_TIME} to preserve strict
 * monotonicity and uniqueness. Consequently, the caller's supplied historical timestamp is
 * overwritten and lost.
 *
 * <p>Contract question for {@code yossarin} (PR #720 owner) before upstream merge:
 * <ol>
 *   <li><b>Option A (recommended):</b> Keep strict monotonicity, tighten Javadoc on
 *       {@code uniqueIdForNanos}/{@code uniqueIdForMicros} to state explicitly that timestamps older
 *       than the last issued ID advance forward, and offer a strict rejecting overload.</li>
 *   <li><b>Option B:</b> Reserve a separate host/file range to issue non-monotonic historical IDs
 *       for back-fill while preserving the supplied timestamp.</li>
 * </ol>
 *
 * <p>This test pins the current PR #720 monotonicity-advancing behavior; it must be updated if
 * Option B or a rejecting overload is selected.
 */
public class PastTimestampReproducerTest {
    @Test
    public void oneHourAgoTimestampIsMovedForwardAndLost() {
        SetTimeProvider clock = new SetTimeProvider(1_700_000_000_000_000_000L);
        try (DistributedUniqueTimeProvider tp = DistributedUniqueTimeProvider.forHostId(1)) {
            tp.provider(clock);
            long nowId = tp.currentTimeNanos();
            long oneHourAgo = clock.currentTimeNanos() - 3_600_000_000_000L;
            long pastId = tp.uniqueIdForNanos(oneHourAgo);
            long readBackTs = DistributedUniqueTimeProvider.timestampFor(pastId);
            long nowTs = DistributedUniqueTimeProvider.timestampFor(nowId);
            System.out.println("JIRA-105 REPRODUCER: nowTs=" + nowTs
                    + " oneHourAgo=" + oneHourAgo
                    + " pastIdReadBackTs=" + readBackTs
                    + " deltaNanosFromSupplied=" + (readBackTs - oneHourAgo));
            // Confirms the supplied historical timestamp was NOT preserved.
            assertTrue("Expected past ID timestamp to be moved forward past nowTs (original time lost)",
                    readBackTs >= nowTs && readBackTs != oneHourAgo);
        }
    }
}
