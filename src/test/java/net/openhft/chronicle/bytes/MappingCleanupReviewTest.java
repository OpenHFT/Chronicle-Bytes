/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import net.openhft.chronicle.core.io.BackgroundResourceReleaser;
import net.openhft.chronicle.core.io.ReferenceOwner;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

public class MappingCleanupReviewTest {
    @Test
    public void dualFailureKeepsSuppressedCause() throws Exception {
        File file = Files.createTempFile("review-mapping", ".dat").toFile();
        ReferenceOwner owner = ReferenceOwner.temporary("review-unpublished");
        RuntimeException primary = new IllegalStateException("setup");
        RuntimeException cleanup = new IllegalStateException("release");
        AtomicReference<MappedBytesStore> created = new AtomicReference<>();
        try (MappedFile mapped = MappedFile.mappedFile(file, 65536, 0)) {
            mapped.syncMode(SyncMode.SYNC);
            RuntimeException actual = assertThrows(RuntimeException.class,
                    () -> mapped.acquireByteStore(owner, 0, null, (o, m, s, a, c, safe, page) -> {
                        MappedBytesStore store = new MappedBytesStore(o, m, s, a, c, safe, page) {
                            @Override
                            public void syncMode(SyncMode syncMode) {
                                throw primary;
                            }

                            @Override
                            public void release(ReferenceOwner id) {
                                super.release(id);
                                if (refCount() == 0)
                                    throw cleanup;
                            }
                        };
                        created.set(store);
                        return store;
                    }));
            assertSame(primary, actual);
            assertEquals(0, created.get().refCount());
            assertEquals(1, actual.getSuppressed().length);
            assertSame(cleanup, actual.getSuppressed()[0]);
        } finally {
            BackgroundResourceReleaser.releasePendingResources();
            Files.deleteIfExists(file.toPath());
        }
    }
}
