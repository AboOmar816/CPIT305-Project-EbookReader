/** Simple model object: one ebook (from a search result or from the local library). */
public class Book {
    private final int id;            // Project Gutenberg id
    private final String title;
    private final String author;
    private final String textUrl;    // where the plain-text version can be downloaded
    private String filePath;         // local file (null until downloaded)

    public Book(int id, String title, String author, String textUrl) {
        this.id = id;
        this.title = title;
        this.author = author;
        this.textUrl = textUrl;
    }

    public int getId() { return id; }
    public String getTitle() { return title; }
    public String getAuthor() { return author; }
    public String getTextUrl() { return textUrl; }
    public String getFilePath() { return filePath; }
    public void setFilePath(String filePath) { this.filePath = filePath; }

    @Override
    public String toString() { return title + "  -  " + author; }
}
