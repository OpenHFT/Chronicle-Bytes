/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import net.openhft.chronicle.bytes.domestic.ReentrantFileLock;
import net.openhft.chronicle.core.Jvm;
import net.openhft.chronicle.core.OS;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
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

    @Test
    void multiThreadAndReentrantLockContentionPreservesLargestGrowth() throws Exception {
        File target = directory.resolve("contended.dat").toFile();
        int threads = 8;
        CyclicBarrier start = new CyclicBarrier(threads);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<Void>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                final long requested = 4096L * (i + 1);
                futures.add(pool.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    MappedFile mf = MappedFile.mappedFile(new File(target.getPath()), requested, 4096, 0, false);
                    mf.releaseLast();
                    return null;
                }));
            }
            for (Future<Void> f : futures)
                f.get(15, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        long expected = OS.mapAlign(4096L * threads, PageUtil.getPageSize(target.getAbsolutePath()));
        assertEquals(expected, target.length());

        // Same-thread re-entrant lock acquisition must not throw OverlappingFileLockException.
        long larger = OS.mapAlign(expected * 2, PageUtil.getPageSize(target.getAbsolutePath()));
        try (RandomAccessFile outer = new RandomAccessFile(target, "rw");
             FileLock lock = ReentrantFileLock.lock(target, outer.getChannel())) {
            MappedFile mf = MappedFile.mappedFile(target, larger, 4096, 0, false);
            mf.releaseLast();
            assertTrue(lock.isValid());
        }
        assertEquals(larger, target.length());
    }

    @Test
    void crossProcessFileLockContentionWaitsAndPreservesExternalGrowth() throws Exception {
        File target = directory.resolve("cross-process.dat").toFile();
        File readyFlag = directory.resolve("locked.ready").toFile();
        File releaseFlag = directory.resolve("release.now").toFile();
        String javaBin = Paths.get(System.getProperty("java.home"), "bin", "java").toString();
        ProcessBuilder pb = new ProcessBuilder(
                javaBin,
                "-cp", System.getProperty("java.class.path"),
                ExternalLockHolder.class.getName(),
                target.getAbsolutePath(),
                readyFlag.getAbsolutePath(),
                releaseFlag.getAbsolutePath());
        pb.redirectErrorStream(true);
        Process child = pb.start();
        try {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
            while (!readyFlag.exists() && child.isAlive() && System.nanoTime() < deadline)
                Thread.sleep(10);
            assertTrue(readyFlag.exists(), "child process did not acquire lock in time");

            FutureTask<Void> opener = new FutureTask<>(() -> {
                MappedFile.mappedFile(target, 4096, 4096, 0, false).releaseLast();
                return null;
            });
            Thread thread = new Thread(opener, "contended-opener");
            thread.start();
            try {
                // Give opener time to reach ReentrantFileLock.lock and block on the child's OS lock.
                Thread.sleep(100);
                assertFalse(opener.isDone(), "opener should wait while external process holds exclusive lock");
                assertTrue(releaseFlag.createNewFile());
                opener.get(15, TimeUnit.SECONDS);
            } finally {
                if (!releaseFlag.exists())
                    releaseFlag.createNewFile();
                thread.join(15000);
            }
            assertEquals(0, child.waitFor());
            assertEquals(65536L, target.length());
            try (RandomAccessFile reader = new RandomAccessFile(target, "r")) {
                assertEquals((byte) 0x5A, reader.readByte());
                reader.seek(65535L);
                assertEquals((byte) 0xA5, reader.readByte());
            }
        } finally {
            child.destroyForcibly();
        }
    }

    @Test
    void checkedFailureClosesRandomAccessFilePreservesExceptionAndAllowsRetry() throws Exception {
        for (Exception injected : new Exception[]{new IOException("injected-io"), new Exception("injected-checked")}) {
            File target = directory.resolve("checked-" + injected.getMessage() + ".dat").toFile();
            AtomicBoolean failOnce = new AtomicBoolean(true);
            File failingFile = new File(target.getPath()) {
                private static final long serialVersionUID = 1L;

                @Override
                public String getAbsolutePath() {
                    if (failOnce.getAndSet(false))
                        throw Jvm.rethrow(injected);
                    return super.getAbsolutePath();
                }
            };

            Throwable thrown = assertThrows(Throwable.class,
                    () -> MappedFile.mappedFile(failingFile, 4096, 4096, 0, false));
            assertSame(injected, thrown);

            Path procFd = Paths.get("/proc/self/fd");
            if (Files.isDirectory(procFd)) {
                Path canonical = target.getCanonicalFile().toPath();
                try (Stream<Path> fds = Files.list(procFd)) {
                    long openMatches = fds.filter(fd -> {
                        try {
                            return Files.readSymbolicLink(fd).equals(canonical);
                        } catch (IOException ignored) {
                            return false;
                        }
                    }).count();
                    assertEquals(0L, openMatches, "RandomAccessFile descriptor leaked after failure");
                }
            }

            MappedFile retry = MappedFile.mappedFile(failingFile, 4096, 4096, 0, false);
            retry.releaseLast();
            assertTrue(target.length() >= 4096L);
            assertTrue(target.delete());
        }
    }

    @Test
    void closeOnFailureAttachesSuppressedCloseException() throws IOException {
        Exception primary = new Exception("primary-checked");
        IOException closeFailure = new IOException("secondary-close");
        MappedFile.closeOnFailure(() -> {
            throw closeFailure;
        }, primary);
        assertEquals(1, primary.getSuppressed().length);
        assertSame(closeFailure, primary.getSuppressed()[0]);
    }

    public static final class ExternalLockHolder {
        private ExternalLockHolder() {
        }

        public static void main(String[] args) throws Exception {
            File target = new File(args[0]);
            File ready = new File(args[1]);
            File release = new File(args[2]);
            try (RandomAccessFile raf = new RandomAccessFile(target, "rw");
                 FileLock lock = raf.getChannel().lock()) {
                assertTrue(lock.isValid());
                assertTrue(ready.createNewFile());
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
                while (!release.exists() && System.nanoTime() < deadline)
                    Thread.sleep(10);
                raf.setLength(65536L);
                raf.seek(0L);
                raf.writeByte(0x5A);
                raf.seek(65535L);
                raf.writeByte(0xA5);
            }
        }
    }
}
