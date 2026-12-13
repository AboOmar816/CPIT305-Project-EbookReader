import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * MULTITHREADING: a pool of worker threads that download books in parallel.
 * The GUI thread is the PRODUCER (submit) and the workers are CONSUMERS (queue.take()).
 * A synchronized set prevents the same book being downloaded twice.
 */
public class DownloadManager {
    public interface Listener {                       // called from worker threads
        void onStart(Book b);
        void onProgress(Book b, int percent);
        void onDone(Book b);
        void onError(Book b, String message);
    }

    private final BlockingQueue<Book> queue = new LinkedBlockingQueue<>();
    private final Set<Integer> active = new HashSet<>();      // guarded by "this"
    private final List<Thread> workers = new ArrayList<>();
    private final GutenbergClient client;
    private final LibraryDatabase db;
    private final Path folder;
    private final Listener listener;

    public DownloadManager(GutenbergClient client, LibraryDatabase db, Path folder,
                           Listener listener, int workerCount) {
        this.client = client;
        this.db = db;
        this.folder = folder;
        this.listener = listener;
        for (int i = 1; i <= workerCount; i++) {
            Thread t = new Thread(this::workerLoop, "downloader-" + i);
            t.setDaemon(true);
            workers.add(t);
            t.start();
        }
    }

    /** @return false if this book is already queued or downloading */
    public synchronized boolean submit(Book book) {
        if (!active.add(book.getId())) return false;
        queue.offer(book);
        AppLogger.log("Queued: " + book.getTitle());
        return true;
    }

    private void workerLoop() {
        try {
            while (!Thread.currentThread().isInterrupted()) {
                Book book = queue.take();             // blocks until a book is waiting
                process(book);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();       // shutdown requested
        }
    }

    private void process(Book book) {
        listener.onStart(book);
        try {
            Path file = client.download(book, folder, pct -> listener.onProgress(book, pct));
            book.setFilePath(file.toString());
            db.addBook(book);
            AppLogger.log("Downloaded: " + book.getTitle() + " -> " + file);
            listener.onDone(book);
        } catch (EbookException e) {
            AppLogger.log("FAILED: " + book.getTitle() + " : " + e.getMessage());
            listener.onError(book, e.getMessage());
        } finally {
            synchronized (this) { active.remove(book.getId()); }
        }
    }

    public void shutdown() {
        for (Thread t : workers) t.interrupt();
        for (Thread t : workers) {
            try { t.join(1000); }                     // wait (max 1 s) for each worker to finish
            catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
    }
}
