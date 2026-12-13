import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.regex.*;
import java.util.zip.GZIPInputStream;

/**
 * NETWORKING: talks to Project Gutenberg (open, public-domain ebooks).
 *
 * Search strategy (the free Gutendex API is sometimes slow, so we have a safety net):
 *   1. If the official Gutenberg catalog is already saved locally -> search it (fast, works offline).
 *   2. Otherwise try the Gutendex web API once (HttpClient, JSON).
 *   3. If Gutendex fails -> download the official catalog (pg_catalog.csv.gz, ~5 MB) once, then search it.
 *
 * download(): URLConnection + byte streams, with timeouts and progress reporting.
 */
public class GutenbergClient {
    public interface ProgressListener { void onProgress(int percent); }   // -1 = unknown size

    private static final String API_URL = "https://gutendex.com/books?search=";
    private static final String CATALOG_URL = "https://www.gutenberg.org/cache/epub/feeds/pg_catalog.csv.gz";
    private static final Path CATALOG = Paths.get("data", "pg_catalog.csv.gz");
    private static final String USER_AGENT = "CPIT305-EbookReader/1.0";
    private static final int MAX_RESULTS = 40;

    private static final Pattern TITLE = Pattern.compile("\"title\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");
    private static final Pattern AUTHOR = Pattern.compile("\"authors\"\\s*:\\s*\\[\\s*\\{\\s*\"name\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");
    private static final Pattern TEXT_URL = Pattern.compile("\"text/plain[^\"]*\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern ID = Pattern.compile("^\\s*(\\d+)");

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private List<String[]> catalog;   // cached rows: {id, title, author, language}

    // ------------------------------------------------------------------ search
    public List<Book> search(String query) throws EbookException {
        if (query == null || query.isBlank())
            throw new EbookException("Please type a title or an author to search for.");
        if (Files.exists(CATALOG)) return searchCatalog(query);
        try {
            return searchGutendex(query);
        } catch (EbookException online) {
            AppLogger.log("Gutendex failed (" + online.getMessage() + "); downloading the offline catalog");
            downloadCatalog();
            return searchCatalog(query);
        }
    }

    private List<Book> searchGutendex(String query) throws EbookException {
        try {
            String url = API_URL + URLEncoder.encode(query.trim(), StandardCharsets.UTF_8);
            HttpRequest request = HttpRequest.newBuilder()
                    .GET().uri(URI.create(url))
                    .timeout(Duration.ofSeconds(15))
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "application/json")
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200)
                throw new EbookException("The book server answered with HTTP " + response.statusCode() + ".");
            return parse(response.body());
        } catch (HttpTimeoutException e) {
            throw new EbookException("The book server (gutendex.com) did not answer in time.", e);
        } catch (IOException e) {
            throw new EbookException("Network problem while searching: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new EbookException("The search was cancelled.", e);
        }
    }

    /** Minimal JSON extraction (no external library needed). */
    static List<Book> parse(String json) {
        List<Book> books = new ArrayList<>();
        Matcher start = Pattern.compile("\"results\"\\s*:\\s*\\[").matcher(json);
        if (!start.find()) return books;
        String[] chunks = json.substring(start.end()).split("\\{\\s*\"id\"\\s*:");
        for (int i = 1; i < chunks.length; i++) {
            String c = chunks[i];
            Matcher id = ID.matcher(c);
            Matcher title = TITLE.matcher(c);
            if (!id.find() || !title.find()) continue;
            int bookId = Integer.parseInt(id.group(1));
            Matcher author = AUTHOR.matcher(c);
            Matcher text = TEXT_URL.matcher(c);
            String url = text.find() ? text.group(1) : textUrl(bookId);
            books.add(new Book(bookId, unescape(title.group(1)),
                    author.find() ? unescape(author.group(1)) : "Unknown author", url));
        }
        return books;
    }

    private static String unescape(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch != '\\' || i + 1 >= s.length()) { sb.append(ch); continue; }
            char n = s.charAt(++i);
            switch (n) {
                case 'n': sb.append(' '); break;
                case 't': sb.append(' '); break;
                case 'u':
                    if (i + 4 < s.length()) {
                        try { sb.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16)); i += 4; }
                        catch (NumberFormatException e) { sb.append('u'); }
                    }
                    break;
                default: sb.append(n);   // \" \\ \/
            }
        }
        return sb.toString();
    }

    private static String textUrl(int id) {
        return "https://www.gutenberg.org/cache/epub/" + id + "/pg" + id + ".txt";
    }

    // ------------------------------------------------------------------ offline catalog
    private void downloadCatalog() throws EbookException {
        Path part = Paths.get("data", "pg_catalog.csv.gz.part");
        fetchToFile(CATALOG_URL, part, null);
        try {
            Files.move(part, CATALOG, StandardCopyOption.REPLACE_EXISTING);
            catalog = null;
            AppLogger.log("Catalog saved to " + CATALOG);
        } catch (IOException e) {
            throw new EbookException("Could not save the catalog: " + e.getMessage(), e);
        }
    }

    private synchronized List<Book> searchCatalog(String query) throws EbookException {
        if (catalog == null) catalog = loadCatalog();
        String[] words = query.toLowerCase().trim().split("\\s+");
        List<Book> english = new ArrayList<>();
        List<Book> others = new ArrayList<>();
        for (String[] row : catalog) {
            String text = (row[1] + " " + row[2]).toLowerCase();
            boolean all = true;
            for (String w : words) if (!text.contains(w)) { all = false; break; }
            if (!all) continue;
            Book b = new Book(Integer.parseInt(row[0]), row[1], row[2], textUrl(Integer.parseInt(row[0])));
            if (row[3].startsWith("en")) english.add(b); else others.add(b);
            if (english.size() >= MAX_RESULTS) break;
        }
        english.addAll(others);
        return new ArrayList<>(english.subList(0, Math.min(MAX_RESULTS, english.size())));
    }

    /** IOSTREAMS: GZIPInputStream -> InputStreamReader -> BufferedReader, parsed as CSV. */
    private List<String[]> loadCatalog() throws EbookException {
        List<String[]> rows = new ArrayList<>();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(
                new GZIPInputStream(new FileInputStream(CATALOG.toFile())), StandardCharsets.UTF_8), 1 << 16)) {
            List<String> header = readRecord(br);
            if (header == null) throw new IOException("empty catalog");
            if (!header.isEmpty() && header.get(0).startsWith("\uFEFF"))
                header.set(0, header.get(0).substring(1));
            int iId = header.indexOf("Text#"), iType = header.indexOf("Type"), iTitle = header.indexOf("Title"),
                iLang = header.indexOf("Language"), iAuthor = header.indexOf("Authors");
            if (iId < 0 || iType < 0 || iTitle < 0 || iLang < 0 || iAuthor < 0)
                throw new IOException("unexpected catalog format");
            int need = Math.max(Math.max(iId, iType), Math.max(Math.max(iTitle, iLang), iAuthor));
            List<String> rec;
            while ((rec = readRecord(br)) != null) {
                if (rec.size() <= need || !"Text".equals(rec.get(iType))) continue;
                String id = rec.get(iId).trim();
                if (!id.matches("\\d+")) continue;
                String title = rec.get(iTitle).replaceAll("\\s+", " ").trim();
                String author = rec.get(iAuthor).split(";")[0].replaceAll(",\\s*[\\d?].*$", "").trim();
                if (author.isEmpty()) author = "Unknown author";
                rows.add(new String[]{id, title, author, rec.get(iLang).trim()});
            }
        } catch (IOException e) {
            try { Files.deleteIfExists(CATALOG); } catch (IOException ignored) { }   // corrupt: fetch again next time
            throw new EbookException("The offline catalog was unreadable. Please search again to re-download it.", e);
        }
        return rows;
    }

    /** Reads one CSV record (handles quotes, commas and line breaks inside quotes). null at end of file. */
    private static List<String> readRecord(BufferedReader r) throws IOException {
        int c = r.read();
        if (c == -1) return null;
        List<String> fields = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        boolean quoted = false;
        while (true) {
            if (c == -1) { fields.add(sb.toString()); return fields; }
            char ch = (char) c;
            if (quoted) {
                if (ch == '"') {
                    r.mark(1);
                    int next = r.read();
                    if (next == '"') sb.append('"');
                    else { quoted = false; if (next != -1) r.reset(); }
                } else sb.append(ch);
            } else if (ch == '"') quoted = true;
            else if (ch == ',') { fields.add(sb.toString()); sb.setLength(0); }
            else if (ch == '\n') { fields.add(sb.toString()); return fields; }
            else if (ch != '\r') sb.append(ch);
            c = r.read();
        }
    }

    // ------------------------------------------------------------------ download
    /** Download the plain-text book into dir and return the local file. Runs on a worker thread. */
    public Path download(Book book, Path dir, ProgressListener listener) throws EbookException {
        Path target = dir.resolve("pg" + book.getId() + ".txt");
        fetchToFile(book.getTextUrl(), target, listener);
        return target;
    }

    private void fetchToFile(String address, Path target, ProgressListener listener) throws EbookException {
        try {
            Path parent = target.toAbsolutePath().getParent();
            Files.createDirectories(parent);
            URLConnection conn = URI.create(address).toURL().openConnection();
            conn.setConnectTimeout(20_000);   // max wait to connect
            conn.setReadTimeout(30_000);      // max wait for data -> SocketTimeoutException
            conn.setRequestProperty("User-Agent", USER_AGENT);
            conn.connect();
            if (conn instanceof HttpURLConnection) {
                int code = ((HttpURLConnection) conn).getResponseCode();
                if (code != HttpURLConnection.HTTP_OK)
                    throw new EbookException("Download failed: server answered HTTP " + code + ".");
            }
            long total = conn.getContentLengthLong();
            try (InputStream in = new BufferedInputStream(conn.getInputStream());
                 OutputStream out = new BufferedOutputStream(new FileOutputStream(target.toFile()))) {
                byte[] buffer = new byte[8192];
                long done = 0;
                int n, lastPct = -2;
                while ((n = in.read(buffer)) != -1) {
                    if (Thread.currentThread().isInterrupted())
                        throw new EbookException("Download cancelled.");
                    out.write(buffer, 0, n);
                    done += n;
                    int pct = total > 0 ? (int) (done * 100 / total) : -1;
                    if (pct != lastPct && listener != null) { lastPct = pct; listener.onProgress(pct); }
                }
            }
        } catch (SocketTimeoutException e) {
            deleteQuietly(target);
            throw new EbookException("The connection timed out while downloading.", e);
        } catch (UnknownHostException e) {
            deleteQuietly(target);
            throw new EbookException("Cannot reach the server. Check your internet connection.", e);
        } catch (IOException | IllegalArgumentException e) {
            deleteQuietly(target);
            throw new EbookException("Download failed: " + e.getMessage(), e);
        } catch (EbookException e) {
            deleteQuietly(target);
            throw e;
        }
    }

    private static void deleteQuietly(Path p) {
        try { Files.deleteIfExists(p); } catch (IOException ignored) { }
    }
}
