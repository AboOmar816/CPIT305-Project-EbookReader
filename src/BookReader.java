import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** IOSTREAMS: reads a downloaded text book line by line and splits it into pages. */
public class BookReader {
    public static final int LINES_PER_PAGE = 35;

    public static List<String> loadPages(Path file) throws EbookException {
        List<String> pages = new ArrayList<>();
        // connected streams: FileInputStream -> InputStreamReader (UTF-8) -> BufferedReader
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(new FileInputStream(file.toFile()), StandardCharsets.UTF_8))) {
            StringBuilder page = new StringBuilder();
            int lines = 0;
            String line;
            while ((line = br.readLine()) != null) {
                if (pages.isEmpty() && lines == 0 && line.startsWith("\uFEFF")) line = line.substring(1);  // BOM
                page.append(line).append('\n');
                if (++lines == LINES_PER_PAGE) {
                    pages.add(page.toString());
                    page.setLength(0);
                    lines = 0;
                }
            }
            if (lines > 0) pages.add(page.toString());
        } catch (FileNotFoundException e) {
            throw new EbookException("The book file is missing: " + file + ". Delete it from the library and download it again.", e);
        } catch (IOException e) {
            throw new EbookException("Could not read the book: " + e.getMessage(), e);
        }
        if (pages.isEmpty()) throw new EbookException("This book file is empty.");
        return pages;
    }
}
