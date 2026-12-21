/*
 * Copyright 2013-2026 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConcurrentMappedGrowthTest {
    @TempDir
    Path directory;

    @Test
    void staleCapacityCannotDiscardLargerWritersData() throws Exception {
        File target = directory.resolve("mapped.dat").toFile();
        CountDownLatch observedShortFile = new CountDownLatch(1);
        CountDownLatch resume = new CountDownLatch(1);
        AtomicBoolean first = new AtomicBoolean(true);
        File delayed = new File(target.getPath()) {
            private static final long serialVersionUID = 1L;

            @Override
            public String getAbsolutePath() {
                // The page-size lookup follows the fast length check.
                if (first.getAndSet(false)) {
                    observedShortFile.countDown();
                    try {
                        assertTrue(resume.await(10, TimeUnit.SECONDS));
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError(ex);
                    }
                }
                return super.getAbsolutePath();
            }
        };
        FutureTask<Void> shortOpen = new FutureTask<>(() -> {
            MappedFile.mappedFile(delayed, 4096, 4096, 0, false).releaseLast();
            return null;
        });
        Thread thread = new Thread(shortOpen, "smaller-capacity");
        thread.start();
        byte[] pattern = new byte[65536];
        for (int i = 0; i < pattern.length; i++)
            pattern[i] = (byte) (i * 17 + 5);
        try {
            assertTrue(observedShortFile.await(10, TimeUnit.SECONDS));
            MappedFile.mappedFile(target, pattern.length, 4096, 0, false).releaseLast();
            try (RandomAccessFile writer = new RandomAccessFile(target, "rw")) {
                writer.write(pattern);
            }
        } finally {
            resume.countDown();
            thread.join(10000);
        }
        shortOpen.get(10, TimeUnit.SECONDS);
        try (RandomAccessFile reader = new RandomAccessFile(target, "r")) {
            assertEquals(pattern.length, reader.length(), "stale open shortened the file");
            byte[] result = new byte[pattern.length];
            reader.readFully(result);
            assertArrayEquals(pattern, result);
        }
    }
}
