public class Book {
    private final int id;            
    private final String title;
    private final String author;
    private final String textUrl;    
    private String filePath;         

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
