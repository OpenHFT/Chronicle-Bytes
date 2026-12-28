/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes.internal;

import net.openhft.chronicle.bytes.MappedBytes;
import net.openhft.chronicle.core.Jvm;
import net.openhft.chronicle.core.io.BackgroundResourceReleaser;
import net.openhft.chronicle.core.io.IOTools;
import net.openhft.chronicle.core.onoes.ExceptionKey;
import net.openhft.chronicle.core.onoes.LogLevel;
import org.junit.Test;

import java.io.File;
import java.lang.reflect.Constructor;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SingleMappedFileZeroOpensTest {

    private static Throwable newSimulatedEncapsulationException() {
        try {
            Class<?> cls = Class.forName("java.lang.reflect.InaccessibleObjectException");
            Constructor<?> ctor = cls.getDeclaredConstructor(String.class);
            return (Throwable) ctor.newInstance("simulated zero --add-opens java.base encapsulation");
        } catch (Throwable java8Fallback) {
            return new IllegalAccessException("simulated encapsulation fallback");
        }
    }

    @Test
    public void singleMappedFileOpensWithZeroWarningsAcrossRepeatedInstantiations() throws Exception {
        File file1 = IOTools.createTempFile("smf-zero-opens-1.dat");
        File file2 = IOTools.createTempFile("smf-zero-opens-2.dat");
        SingleMappedFile.resetInterruptCloseDisableEncapsulatedForTesting();
        Map<ExceptionKey, Integer> recorded = Jvm.recordExceptions(true, false, false);
        try {
            try (MappedBytes mb1 = MappedBytes.singleMappedBytes(file1, 65536L)) {
                assertTrue(mb1.mappedFile() instanceof SingleMappedFile);
                mb1.writeLong(0L, 0x0102030405060708L);
                assertEquals(0x0102030405060708L, mb1.readLong(0L));
            }
            try (MappedBytes mb2 = MappedBytes.singleMappedBytes(file2, 65536L)) {
                assertTrue(mb2.mappedFile() instanceof SingleMappedFile);
                mb2.writeLong(0L, 0x1122334455667788L);
                assertEquals(0x1122334455667788L, mb2.readLong(0L));
            }
            BackgroundResourceReleaser.releasePendingResources();
            assertFalse("Expected zero WARN/ERROR entries, got: " + recorded, Jvm.hasException(recorded));
        } finally {
            Jvm.resetExceptionHandlers();
            BackgroundResourceReleaser.releasePendingResources();
            file1.delete();
            file2.delete();
        }
    }

    @Test
    public void moduleEncapsulationCachesVolatileGuardAndLogsAtDebugOnceWithoutWarn() {
        Throwable encap = newSimulatedEncapsulationException();
        assertTrue(SingleMappedFile.isModuleEncapsulationFailure(encap));
        assertTrue(SingleMappedFile.isModuleEncapsulationFailure(
                new IllegalAccessException("simulated sun.nio.ch IllegalAccessException")));

        SingleMappedFile.resetInterruptCloseDisableEncapsulatedForTesting();
        Map<ExceptionKey, Integer> recorded = Jvm.recordExceptions(true, false, false);
        try {
            assertFalse(SingleMappedFile.isInterruptCloseDisableEncapsulated());
            SingleMappedFile.handleInterruptDisableFailure(SingleMappedFile.class, encap);
            SingleMappedFile.handleInterruptDisableFailure(SingleMappedFile.class, encap);
            SingleMappedFile.handleInterruptDisableFailure(SingleMappedFile.class, encap);

            assertTrue(SingleMappedFile.isInterruptCloseDisableEncapsulated());
            assertFalse("Encapsulation must not record WARN/ERROR: " + recorded, Jvm.hasException(recorded));

            int debugCount = 0;
            for (Map.Entry<ExceptionKey, Integer> entry : recorded.entrySet()) {
                if (entry.getKey().level() == LogLevel.DEBUG
                        && entry.getKey().clazz() == SingleMappedFile.class
                        && entry.getKey().message().contains("Couldn't disable close on interrupt")) {
                    debugCount += entry.getValue();
                }
            }
            assertEquals("Expected exactly one cached DEBUG record across repeated opens", 1, debugCount);
        } finally {
            SingleMappedFile.resetInterruptCloseDisableEncapsulatedForTesting();
            Jvm.resetExceptionHandlers();
        }
    }

    @Test
    public void unexpectedFailurePreservesJvmWarnAndDoesNotCacheEncapsulationFlag() {
        IllegalArgumentException unexpected = new IllegalArgumentException("synthetic unexpected channel error");
        assertFalse(SingleMappedFile.isModuleEncapsulationFailure(unexpected));

        SingleMappedFile.resetInterruptCloseDisableEncapsulatedForTesting();
        Map<ExceptionKey, Integer> recorded = Jvm.recordExceptions(true, false, false);
        try {
            SingleMappedFile.handleInterruptDisableFailure(SingleMappedFile.class, unexpected);
            assertFalse(SingleMappedFile.isInterruptCloseDisableEncapsulated());
            assertTrue("Unexpected error must still record WARN", Jvm.hasException(recorded));
        } finally {
            SingleMappedFile.resetInterruptCloseDisableEncapsulatedForTesting();
            Jvm.resetExceptionHandlers();
        }
    }
}
