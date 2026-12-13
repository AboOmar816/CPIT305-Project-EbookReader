import java.sql.*;
import java.util.*;

/**
 * DATABASE (JDBC + Apache Derby): stores the downloaded-books library and reading bookmarks.
 * Uses PreparedStatements. Methods are synchronized because several download threads
 * and the GUI thread share this one connection.
 *
 * Embedded mode (no server needed). To use the course's network server instead, change URL to
 *   "jdbc:derby://localhost:1527/ebookLibraryDB;create=true"   (and put derbyclient.jar on the classpath)
 */
public class LibraryDatabase {
    private static final String URL = "jdbc:derby:data/ebookLibraryDB;create=true";
    private final Connection conn;

    public LibraryDatabase() throws EbookException {
        try {
            conn = DriverManager.getConnection(URL);
            createTables();
        } catch (SQLException e) {
            throw new EbookException("Cannot open the database (is derby.jar on the classpath?): "
                    + e.getMessage(), e);
        }
    }

    private void createTables() throws SQLException {
        try (Statement st = conn.createStatement()) {
            try {
                st.executeUpdate("CREATE TABLE books (gutenberg_id INT NOT NULL PRIMARY KEY, "
                        + "title VARCHAR(500), author VARCHAR(300), file_path VARCHAR(600), "
                        + "downloaded_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
            } catch (SQLException e) { if (!"X0Y32".equals(e.getSQLState())) throw e; }   // X0Y32 = already exists
            try {
                st.executeUpdate("CREATE TABLE bookmarks (gutenberg_id INT NOT NULL PRIMARY KEY, page INT)");
            } catch (SQLException e) { if (!"X0Y32".equals(e.getSQLState())) throw e; }
        }
    }

    public synchronized void addBook(Book b) throws EbookException {
        String update = "UPDATE books SET title=?, author=?, file_path=? WHERE gutenberg_id=?";
        String insert = "INSERT INTO books (gutenberg_id, title, author, file_path) VALUES (?,?,?,?)";
        try (PreparedStatement u = conn.prepareStatement(update)) {
            u.setString(1, cut(b.getTitle(), 500));
            u.setString(2, cut(b.getAuthor(), 300));
            u.setString(3, cut(b.getFilePath(), 600));
            u.setInt(4, b.getId());
            if (u.executeUpdate() == 0) {
                try (PreparedStatement i = conn.prepareStatement(insert)) {
                    i.setInt(1, b.getId());
                    i.setString(2, cut(b.getTitle(), 500));
                    i.setString(3, cut(b.getAuthor(), 300));
                    i.setString(4, cut(b.getFilePath(), 600));
                    i.executeUpdate();
                }
            }
        } catch (SQLException e) {
            throw wrap("save the book", e);
        }
    }

    public synchronized List<Book> getAllBooks() throws EbookException {
        List<Book> list = new ArrayList<>();
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT gutenberg_id, title, author, file_path FROM books ORDER BY title")) {
            while (rs.next()) {
                Book b = new Book(rs.getInt("gutenberg_id"), rs.getString("title"), rs.getString("author"), null);
                b.setFilePath(rs.getString("file_path"));
                list.add(b);
            }
        } catch (SQLException e) {
            throw wrap("read the library", e);
        }
        return list;
    }

    public synchronized boolean isDownloaded(int id) throws EbookException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT 1 FROM books WHERE gutenberg_id=?")) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) { return rs.next(); }
        } catch (SQLException e) {
            throw wrap("check the library", e);
        }
    }

    public synchronized void deleteBook(int id) throws EbookException {
        try (PreparedStatement a = conn.prepareStatement("DELETE FROM bookmarks WHERE gutenberg_id=?");
             PreparedStatement b = conn.prepareStatement("DELETE FROM books WHERE gutenberg_id=?")) {
            a.setInt(1, id); a.executeUpdate();
            b.setInt(1, id); b.executeUpdate();
        } catch (SQLException e) {
            throw wrap("delete the book", e);
        }
    }

    public synchronized void saveBookmark(int id, int page) throws EbookException {
        try (PreparedStatement u = conn.prepareStatement("UPDATE bookmarks SET page=? WHERE gutenberg_id=?")) {
            u.setInt(1, page);
            u.setInt(2, id);
            if (u.executeUpdate() == 0) {
                try (PreparedStatement i = conn.prepareStatement(
                        "INSERT INTO bookmarks (gutenberg_id, page) VALUES (?,?)")) {
                    i.setInt(1, id);
                    i.setInt(2, page);
                    i.executeUpdate();
                }
            }
        } catch (SQLException e) {
            throw wrap("save the bookmark", e);
        }
    }

    public synchronized int getBookmark(int id) throws EbookException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT page FROM bookmarks WHERE gutenberg_id=?")) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? rs.getInt(1) : 0; }
        } catch (SQLException e) {
            throw wrap("read the bookmark", e);
        }
    }

    public synchronized void close() {
        try { conn.close(); } catch (SQLException ignored) { }
        try { DriverManager.getConnection("jdbc:derby:;shutdown=true"); }
        catch (SQLException expected) { /* Derby always throws on a normal shutdown */ }
    }

    private static String cut(String s, int max) {
        return s == null ? null : (s.length() <= max ? s : s.substring(0, max));
    }

    private static EbookException wrap(String action, SQLException e) {
        return new EbookException("Database error, could not " + action + ": " + e.getMessage(), e);
    }
}
