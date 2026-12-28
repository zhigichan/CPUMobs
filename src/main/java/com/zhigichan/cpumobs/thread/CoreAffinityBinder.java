package com.zhigichan.cpumobs.thread;

import com.zhigichan.cpumobs.debug.ThreadDebugLogger;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

public class CoreAffinityBinder {
    private static final boolean IS_WINDOWS = System.getProperty("os.name").toLowerCase().contains("win");
    private static final MethodHandle GET_CURRENT_THREAD;
    private static final MethodHandle SET_THREAD_AFFINITY_MASK;
    private static final MethodHandle GET_CURRENT_PROCESSOR_NUMBER;

    static {
        MethodHandle getCurrThread = null;
        MethodHandle setAffinity = null;
        MethodHandle getProcNum = null;

        if (IS_WINDOWS) {
            try {
                Class<?> linkerClass = Class.forName("java.lang.foreign.Linker");
                Class<?> lookupClass = Class.forName("java.lang.foreign.SymbolLookup");
                Class<?> fdClass = Class.forName("java.lang.foreign.FunctionDescriptor");
                Class<?> memLayoutClass = Class.forName("java.lang.foreign.MemoryLayout");
                Class<?> valueLayoutClass = Class.forName("java.lang.foreign.ValueLayout");
                Class<?> arenaClass = Class.forName("java.lang.foreign.Arena");
                Class<?> memSegmentClass = Class.forName("java.lang.foreign.MemorySegment");

                Object linker = linkerClass.getMethod("nativeLinker").invoke(null);
                Object globalArena = arenaClass.getMethod("global").invoke(null);
                Object kernel32 = lookupClass.getMethod("libraryLookup", String.class, arenaClass)
                        .invoke(null, "kernel32", globalArena);

                Object addressLayout = valueLayoutClass.getField("ADDRESS").get(null);
                Object jlongLayout = valueLayoutClass.getField("JAVA_LONG").get(null);
                Object jintLayout = valueLayoutClass.getField("JAVA_INT").get(null);

                Class<?> layoutArrayClass = Class.forName("[Ljava.lang.foreign.MemoryLayout;");
                Object emptyLayouts = java.lang.reflect.Array.newInstance(memLayoutClass, 0);
                Object twoLongs = java.lang.reflect.Array.newInstance(memLayoutClass, 2);
                java.lang.reflect.Array.set(twoLongs, 0, addressLayout);
                java.lang.reflect.Array.set(twoLongs, 1, jlongLayout);

                var fdOf = fdClass.getMethod("of", memLayoutClass, layoutArrayClass);
                var downcall = linkerClass.getMethod("downcallHandle", memSegmentClass, fdClass,
                        Class.forName("[Ljava.lang.foreign.Linker$Option;"));
                Object noOptions = java.lang.reflect.Array.newInstance(
                        Class.forName("java.lang.foreign.Linker$Option"), 0);
                var findSym = lookupClass.getMethod("find", String.class);

                Object symThread = ((java.util.Optional<?>) findSym.invoke(kernel32, "GetCurrentThread")).orElseThrow();
                getCurrThread = (MethodHandle) downcall.invoke(linker, symThread, fdOf.invoke(null, addressLayout, emptyLayouts), noOptions);

                Object symAffinity = ((java.util.Optional<?>) findSym.invoke(kernel32, "SetThreadAffinityMask")).orElseThrow();
                setAffinity = (MethodHandle) downcall.invoke(linker, symAffinity, fdOf.invoke(null, jlongLayout, twoLongs), noOptions);

                Object symProc = ((java.util.Optional<?>) findSym.invoke(kernel32, "GetCurrentProcessorNumber")).orElseThrow();
                getProcNum = (MethodHandle) downcall.invoke(linker, symProc, fdOf.invoke(null, jintLayout, emptyLayouts), noOptions);
            } catch (Throwable t) {
                ThreadDebugLogger.log("AFFINITY-ERR", "Не удалось инициализировать FFM: " + t.getMessage());
            }
        }
        GET_CURRENT_THREAD = getCurrThread;
        SET_THREAD_AFFINITY_MASK = setAffinity;
        GET_CURRENT_PROCESSOR_NUMBER = getProcNum;
    }

    public static int getCurrentProcessorCore() {
        if (!IS_WINDOWS || GET_CURRENT_PROCESSOR_NUMBER == null) return -1;
        try {
            return (int) GET_CURRENT_PROCESSOR_NUMBER.invoke();
        } catch (Throwable ignored) {
            return -1;
        }
    }

    public static boolean bindToCore(int coreId) {
        if (!IS_WINDOWS || GET_CURRENT_THREAD == null || SET_THREAD_AFFINITY_MASK == null) return false;
        if (coreId < 0 || coreId >= 64) return false;
        try {
            Object threadHandle = GET_CURRENT_THREAD.invoke();
            long mask = 1L << coreId;
            long prevMask = (long) SET_THREAD_AFFINITY_MASK.invoke(threadHandle, mask);
            if (prevMask != 0L) {
                ThreadDebugLogger.log("AFFINITY", "Поток привязан к ядру Windows #" + coreId);
                return true;
            }
        } catch (Throwable t) {
            ThreadDebugLogger.log("AFFINITY-ERR", "Ошибка привязки ядра #" + coreId + ": " + t.getMessage());
        }
        return false;
    }
}
