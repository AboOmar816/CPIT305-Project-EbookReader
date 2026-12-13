import java.io.*;
import java.nio.file.*;

/** User settings saved with OBJECT SERIALIZATION (ObjectOutputStream / ObjectInputStream). */
public class Settings implements Serializable {
    private static final long serialVersionUID = 1L;
    private static final Path FILE = Paths.get("data", "settings.dat");

    private int fontSize = 17;
    private int lastBookId = -1;
    private int theme = 0;          // reader theme: 0 light, 1 sepia, 2 dark

    public int getFontSize() { return fontSize; }
    public void setFontSize(int fontSize) { this.fontSize = Math.max(10, Math.min(40, fontSize)); }
    public int getTheme() { return theme; }
    public void setTheme(int theme) { this.theme = Math.floorMod(theme, 3); }
    public int getLastBookId() { return lastBookId; }
    public void setLastBookId(int lastBookId) { this.lastBookId = lastBookId; }

    public void save() throws EbookException {
        try {
            Files.createDirectories(FILE.getParent());
            try (ObjectOutputStream out = new ObjectOutputStream(
                    new BufferedOutputStream(new FileOutputStream(FILE.toFile())))) {
                out.writeObject(this);
            }
        } catch (IOException e) {
            throw new EbookException("Could not save settings: " + e.getMessage(), e);
        }
    }

    /** Never fails: if the file is missing or corrupt we simply start with default settings. */
    public static Settings load() {
        if (!Files.exists(FILE)) return new Settings();
        try (ObjectInputStream in = new ObjectInputStream(
                new BufferedInputStream(new FileInputStream(FILE.toFile())))) {
            return (Settings) in.readObject();
        } catch (IOException | ClassNotFoundException e) {
            AppLogger.log("Settings file unreadable, using defaults: " + e);
            return new Settings();
        }
    }
}
