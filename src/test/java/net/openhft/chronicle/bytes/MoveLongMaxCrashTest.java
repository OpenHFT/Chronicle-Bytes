/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import net.openhft.chronicle.bytes.internal.NativeBytesStore;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.BufferOverflowException;
import java.nio.BufferUnderflowException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class MoveLongMaxCrashTest extends BytesTestCommon {

    @Rule
    public final TemporaryFolder tmpDir = new TemporaryFolder();

    private static void runInChild(String mode, String path) throws Exception {
        String javaBin = new File(System.getProperty("java.home"), "bin/java").getAbsolutePath();
        String cp = System.getProperty("java.class.path");
        Process p = new ProcessBuilder(javaBin, "-Xmx256m", "-cp", cp, MoveLongMaxChild.class.getName(), mode, path)
                .redirectErrorStream(true)
                .start();
        StringBuilder sb = new StringBuilder();
        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream()))) {
            String line;
            while ((line = r.readLine()) != null) sb.append(line).append('\n');
        }
        int exit = p.waitFor();
        assertEquals("Child crashed/failed mode=" + mode + " exit=" + exit + " output:\n" + sb, 0, exit);
        assertTrue("Missing OK marker:\n" + sb, sb.toString().contains("OK:" + mode));
    }

    @Test
    public void nativeStoreMoveRejectsLongMaxWithoutCrashing() throws Exception {
        runInChild("native-store", "");
    }

    @Test
    public void elasticDirectMoveNearLongMaxRejectsWithoutCrashing() throws Exception {
        runInChild("elastic-direct", "");
    }

    @Test
    public void chunkedMappedMoveNearLongMaxRejectsWithoutCrashing() throws Exception {
        runInChild("chunked-mapped", new File(tmpDir.newFolder(), "mapped.dat").getAbsolutePath());
    }

    public static class MoveLongMaxChild {
        public static void main(String[] args) throws Exception {
            String mode = args[0];
            if ("native-store".equals(mode)) {
                NativeBytesStore<Void> store = NativeBytesStore.nativeStoreWithFixedCapacity(64);
                try {
                    expectReject(() -> store.move(Long.MAX_VALUE - 4, 0, 4));
                    expectReject(() -> store.move(0, Long.MAX_VALUE - 4, 4));
                    expectReject(() -> store.move(60, 0, 8));
                    expectReject(() -> store.move(0, 60, 8));
                } finally {
                    store.releaseLast();
                }
            } else if ("elastic-direct".equals(mode)) {
                Bytes<Void> b = Bytes.allocateElasticDirect(64);
                try {
                    expectReject(() -> b.move(Long.MAX_VALUE - 4, 0, 4));
                    expectReject(() -> b.move(0, Long.MAX_VALUE - 4, 4));
                } finally {
                    b.releaseLast();
                }
            } else if ("chunked-mapped".equals(mode)) {
                MappedBytes b = MappedBytes.mappedBytes(new File(args[1]), 4096, 4096);
                try {
                    expectReject(() -> b.move(Long.MAX_VALUE - 4, 0, 4));
                    expectReject(() -> b.move(0, Long.MAX_VALUE - 4, 4));
                } finally {
                    b.releaseLast();
                }
            }
            System.out.println("OK:" + mode);
        }

        private static void expectReject(Runnable r) {
            try {
                r.run();
            } catch (IllegalArgumentException | ArithmeticException | BufferOverflowException | BufferUnderflowException | IllegalStateException expected) {
                return;
            }
            throw new AssertionError("Expected rejection exception");
        }
    }
}
