/** Checked exception used by every layer of the application (network, database, files). */
public class EbookException extends Exception {
    public EbookException(String message) { super(message); }
    public EbookException(String message, Throwable cause) { super(message, cause); }
}
