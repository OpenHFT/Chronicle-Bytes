/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import net.openhft.chronicle.core.OS;
import net.openhft.chronicle.core.io.ReferenceOwner;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.assertEquals;

public class SparseMappingLifecycleTest extends BytesTestCommon {

    @Rule
    public TemporaryFolder temporary = new TemporaryFolder();

    private long chunk() {
        return OS.mapAlign(4096);
    }

    @Test
    public void syncModeAllowsSparseAcquisition() throws Exception {
        ReferenceOwner owner = ReferenceOwner.temporary("sparse");
        try (MappedFile file = MappedFile.of(temporary.newFile(), chunk(), 0, false)) {
            MappedBytesStore store = file.acquireByteStore(owner, 2 * chunk());
            try {
                file.syncMode(SyncMode.NONE);
                assertEquals(SyncMode.NONE, store.syncMode());
            } finally {
                store.release(owner);
            }
        }
    }
}
