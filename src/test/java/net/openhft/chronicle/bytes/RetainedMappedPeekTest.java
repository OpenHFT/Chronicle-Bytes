/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import net.openhft.chronicle.core.OS;
import net.openhft.chronicle.core.io.ClosedIllegalStateException;
import net.openhft.chronicle.core.io.ReferenceOwner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class RetainedMappedPeekTest extends BytesTestCommon {
    @Test
    void mappingOwnerAndViewHaveIndependentLifetimes(@TempDir Path root) throws Exception {
        for (boolean single : new boolean[]{true, false}) {
            MappedBytes view = single
                    ? MappedBytes.singleMappedBytes(root.resolve("single").toFile(), OS.SAFE_PAGE_SIZE)
                    : MappedBytes.mappedBytes(root.resolve("chunked").toFile(), OS.SAFE_PAGE_SIZE);
            ReferenceOwner owner = ReferenceOwner.temporary("second reader");
            try {
                view.writeInt(17);
                assertEquals(17, view.peekVolatileInt());
                assertEquals(0, view.readPosition());
                BytesStore<?, ?> store = view.bytesStore();
                store.reserve(owner);
                try {
                    view.close();
                    assertEquals(17, store.readInt(0));
                    assertThrows(ClosedIllegalStateException.class, view::peekVolatileInt);
                } finally {
                    store.release(owner);
                }
            } finally {
                view.close();
            }
        }
    }
}
