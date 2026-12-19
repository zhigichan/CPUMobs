package com.zhigichan.cpumobs.debug;

import org.jctools.queues.MpscUnboundedArrayQueue;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

public final class ThreadDebugLogger {
    private static final MpscUnboundedArrayQueue<String> QUEUE = new MpscUnboundedArrayQueue<>(1024);
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");
    private static final File LOG_FILE = new File("logs/cpumobs-threads.log");
    private static volatile boolean writerStarted = false;

    private ThreadDebugLogger() {
    }

    private static synchronized void ensureWriterStarted() {
        if (writerStarted) return;
        writerStarted = true;
        Thread writer = new Thread(() -> {
            while (!Thread.currentThread().isInterrupted()) {
                try {
                    Thread.sleep(1000L);
                    flushQueue();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            flushQueue();
        }, "CpuMobs-LogWriter");
        writer.setDaemon(true);
        writer.start();
    }

    public static void log(String tag, String message) {
        ensureWriterStarted();
        String line = "[" + LocalTime.now().format(TIME_FMT) + "] [" + tag + "] " + message;
        QUEUE.offer(line);
    }

    public static void clear() {
        QUEUE.clear();
        if (LOG_FILE.getParentFile() != null) {
            LOG_FILE.getParentFile().mkdirs();
        }
        try (FileWriter fw = new FileWriter(LOG_FILE, false)) {
            fw.write("");
        } catch (IOException ignored) {
        }
    }

    private static void flushQueue() {
        if (QUEUE.isEmpty()) return;
        if (LOG_FILE.getParentFile() != null) {
            LOG_FILE.getParentFile().mkdirs();
        }
        try (BufferedWriter bw = new BufferedWriter(new FileWriter(LOG_FILE, true))) {
            String line;
            while ((line = QUEUE.poll()) != null) {
                bw.write(line);
                bw.newLine();
            }
        } catch (IOException ignored) {
        }
    }
}
