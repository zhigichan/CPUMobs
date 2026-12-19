package com.zhigichan.cpumobs.thread;

import com.zhigichan.cpumobs.debug.ThreadDebugLogger;
import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;

public class CoreAffinityBinder {

    // Определяет номер физического ядра CPU, на котором сейчас выполняется вызвавший поток
    public static int getCurrentProcessorCore() {
        String os = System.getProperty("os.name").toLowerCase();
        try {
            Linker linker = Linker.nativeLinker();
            if (os.contains("win")) {
                SymbolLookup kernel32 = SymbolLookup.libraryLookup("kernel32", Arena.global());
                MethodHandle getProc = linker.downcallHandle(
                        kernel32.find("GetCurrentProcessorNumber").orElseThrow(),
                        FunctionDescriptor.of(ValueLayout.JAVA_INT)
                );
                return (int) getProc.invoke();
            } else if (os.contains("linux")) {
                SymbolLookup libc = linker.defaultLookup();
                MethodHandle schedGetCpu = linker.downcallHandle(
                        libc.find("sched_getcpu").orElseThrow(),
                        FunctionDescriptor.of(ValueLayout.JAVA_INT)
                );
                return (int) schedGetCpu.invoke();
            }
        } catch (Throwable ignored) {}
        return -1;
    }

    public static void bindToCore(int coreId) {
        if (coreId == -1 || coreId >= 64) return;
        String os = System.getProperty("os.name").toLowerCase();

        try {
            Linker linker = Linker.nativeLinker();
            if (os.contains("win")) {
                SymbolLookup kernel32 = SymbolLookup.libraryLookup("kernel32", Arena.global());
                MethodHandle getCurrentThread = linker.downcallHandle(
                        kernel32.find("GetCurrentThread").orElseThrow(),
                        FunctionDescriptor.of(ValueLayout.ADDRESS)
                );
                MethodHandle setThreadAffinityMask = linker.downcallHandle(
                        kernel32.find("SetThreadAffinityMask").orElseThrow(),
                        FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG)
                );
                MemorySegment threadHandle = (MemorySegment) getCurrentThread.invoke();
                long mask = 1L << coreId;
                setThreadAffinityMask.invoke(threadHandle, mask);
                ThreadDebugLogger.log("AFFINITY", "Поток привязан к ядру Windows #" + coreId);
            } else if (os.contains("linux")) {
                SymbolLookup libc = linker.defaultLookup();
                MethodHandle schedSetaffinity = linker.downcallHandle(
                        libc.find("sched_setaffinity").orElseThrow(),
                        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_LONG, ValueLayout.ADDRESS)
                );
                try (Arena arena = Arena.ofConfined()) {
                    MemorySegment cpuSet = arena.allocate(128);
                    cpuSet.set(ValueLayout.JAVA_LONG, (coreId / 64) * 8L, 1L << (coreId % 64));
                    schedSetaffinity.invoke(0, 128L, cpuSet);
                    ThreadDebugLogger.log("AFFINITY", "Поток привязан к ядру Linux #" + coreId);
                }
            }
        } catch (Throwable t) {
            ThreadDebugLogger.log("AFFINITY-WARN", "Ядро #" + coreId + " работает через планировщик ОС: " + t.getMessage());
        }
    }
}
