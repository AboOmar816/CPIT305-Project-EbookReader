import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * PRODUCER-CONSUMER logger.
 * Any thread calls log() (producer) -> message goes into a BlockingQueue ->
 * one background "logger" thread (consumer) writes it to data/app.log with a PrintWriter.
 */
public final class AppLogger {
    private static final BlockingQueue<String> QUEUE = new LinkedBlockingQueue<>();
    private static final String STOP = "<<STOP>>";
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static Thread consumer;

    private AppLogger() { }

    public static synchronized void start(Path logFile) {
        if (consumer != null) return;
        consumer = new Thread(() -> {
            try {
                Files.createDirectories(logFile.toAbsolutePath().getParent());
                try (PrintWriter out = new PrintWriter(Files.newBufferedWriter(logFile,
                        StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND))) {
                    String line;
                    while (!(line = QUEUE.take()).equals(STOP)) {   // take() blocks while the queue is empty
                        out.println(line);
                        out.flush();
                    }
                }
            } catch (IOException e) {
                System.err.println("Logger stopped: " + e.getMessage());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, "logger");
        consumer.setDaemon(true);
        consumer.start();
    }

    public static void log(String message) {
        QUEUE.offer(FMT.format(LocalDateTime.now()) + " [" + Thread.currentThread().getName() + "] " + message);
    }

    public static void stop() {
        QUEUE.offer(STOP);
        try {
            if (consumer != null) consumer.join(2000);   // wait for the logger to flush and finish
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
