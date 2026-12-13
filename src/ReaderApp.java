import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.RoundRectangle2D;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutionException;

/**
 * Open Ebook Reader - main window (Swing GUI).
 * Two full pages inside a CardLayout:
 *   "home"   -> Discover (search + download) and My library (book covers)
 *   "reader" -> distraction-free reading page with themes, font size, slider and keyboard navigation
 */
public class ReaderApp extends JFrame {
    private static final Path BOOKS_DIR = Paths.get("data", "books");

    // ---- palette
    private static final Color BG = new Color(0xF4F5F9);
    private static final Color BAR = new Color(0x1F2A44);
    private static final Color ACCENT = new Color(0x4F7CFF);
    private static final Color DANGER = new Color(0xE5484D);
    private static final Color TEXT = new Color(0x1F2937);
    private static final Color MUTED = new Color(0x6B7280);
    private static final Color LINE = new Color(0xE5E7EB);
    private static final Color[] COVERS = {
        new Color(0x4F7CFF), new Color(0x8B5CF6), new Color(0x10B981), new Color(0xF59E0B),
        new Color(0xEF4444), new Color(0x0EA5E9), new Color(0xEC4899), new Color(0x14B8A6)
    };
    // ---- reader themes: light, sepia, dark
    private static final String[] THEME_NAMES = {"Light", "Sepia", "Dark"};
    private static final Color[] THEME_PAGE = {new Color(0xFFFFFF), new Color(0xF4ECD8), new Color(0x1E1E1E)};
    private static final Color[] THEME_TEXT = {new Color(0x222222), new Color(0x5B4636), new Color(0xD4D4D4)};
    private static final Color[] THEME_BAR = {new Color(0xF4F5F9), new Color(0xEADFC4), new Color(0x141414)};
    private static final Color[] THEME_BTN = {new Color(0xE5E7EB), new Color(0xDCCFAE), new Color(0x2D2D2D)};

    private final GutenbergClient client = new GutenbergClient();
    private final LibraryDatabase db;
    private final DownloadManager downloads;
    private final Settings settings = Settings.load();

    // data models
    private final DefaultListModel<Book> resultsModel = new DefaultListModel<>();
    private final DefaultListModel<Book> libraryModel = new DefaultListModel<>();
    private final Set<Integer> libraryIds = new HashSet<>();
    private final HintList resultsList = new HintList(resultsModel);
    private final HintList libraryList = new HintList(libraryModel);

    // page switching
    private CardLayout rootLayout;
    private JPanel root;
    private CardLayout tabLayout;
    private JPanel tabCards;

    // home widgets
    private JTextField searchField;
    private RoundButton searchBtn, downloadBtn, readBtn, removeBtn, continueBtn, discoverTab, libraryTab;
    private final JLabel libraryCount = new JLabel("0 books");
    private final JLabel status = new JLabel("Ready.");
    private final JProgressBar progress = new JProgressBar(0, 100);
    private Book continueBook;

    // reader widgets
    private JPanel readerPage, readerBar, readerFooter;
    private JLabel readerTitle, pageLabel;
    private final JTextArea textArea = new JTextArea();
    private JScrollPane readerScroll;
    private JSlider slider;
    private RoundButton backBtn, themeBtn, smallerBtn, biggerBtn, prevBtn, nextBtn;

    // reader state
    private List<String> pages = new ArrayList<>();
    private Book currentBook;
    private int pageIndex;
    private boolean updatingSlider;

    public ReaderApp() throws EbookException {
        super("Open Ebook Reader");
        db = new LibraryDatabase();
        downloads = new DownloadManager(client, db, BOOKS_DIR, new DownloadListener(), 2);
        buildUi();
        refreshLibrary();
        showTab(libraryModel.isEmpty() ? "discover" : "library");
        applyTheme();
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) { shutdown(); }
        });
        setMinimumSize(new Dimension(900, 600));
        setSize(1120, 760);
        setLocationRelativeTo(null);
    }

    // ================================================================== UI construction
    private void buildUi() {
        rootLayout = new CardLayout();
        root = new JPanel(rootLayout);
        root.add(buildHomePage(), "home");
        root.add(buildReaderPage(), "reader");
        setContentPane(root);
    }

    private JPanel buildHomePage() {
        JPanel page = new JPanel(new BorderLayout());
        page.setBackground(BG);

        // top bar
        JPanel bar = new JPanel(new BorderLayout());
        bar.setBackground(BAR);
        bar.setBorder(BorderFactory.createEmptyBorder(12, 24, 12, 24));
        JLabel logo = new JLabel("Open Ebook Reader");
        logo.setForeground(Color.WHITE);
        logo.setFont(ui(Font.BOLD, 20));
        discoverTab = new RoundButton("Discover", BAR, Color.WHITE);
        libraryTab = new RoundButton("My library", BAR, Color.WHITE);
        discoverTab.addActionListener(e -> showTab("discover"));
        libraryTab.addActionListener(e -> showTab("library"));
        JPanel nav = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        nav.setOpaque(false);
        nav.add(discoverTab);
        nav.add(libraryTab);
        bar.add(logo, BorderLayout.WEST);
        bar.add(nav, BorderLayout.EAST);

        // tab pages
        tabLayout = new CardLayout();
        tabCards = new JPanel(tabLayout);
        tabCards.setOpaque(false);
        tabCards.add(buildDiscoverPage(), "discover");
        tabCards.add(buildLibraryPage(), "library");

        // status bar
        status.setFont(ui(Font.PLAIN, 12));
        status.setForeground(MUTED);
        progress.setPreferredSize(new Dimension(220, 8));
        progress.setBorderPainted(false);
        progress.setForeground(ACCENT);
        progress.setBackground(LINE);
        JPanel statusBar = new JPanel(new BorderLayout(12, 0));
        statusBar.setBackground(Color.WHITE);
        statusBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, LINE),
                BorderFactory.createEmptyBorder(8, 24, 8, 24)));
        statusBar.add(status, BorderLayout.CENTER);
        statusBar.add(progress, BorderLayout.EAST);

        page.add(bar, BorderLayout.NORTH);
        page.add(tabCards, BorderLayout.CENTER);
        page.add(statusBar, BorderLayout.SOUTH);
        return page;
    }

    private JPanel buildDiscoverPage() {
        JPanel page = new JPanel(new BorderLayout(0, 14));
        page.setOpaque(false);
        page.setBorder(BorderFactory.createEmptyBorder(24, 32, 16, 32));

        JLabel heading = new JLabel("Find your next book");
        heading.setFont(ui(Font.BOLD, 26));
        heading.setForeground(TEXT);
        JLabel sub = new JLabel("Search thousands of free, public-domain books from Project Gutenberg.");
        sub.setFont(ui(Font.PLAIN, 14));
        sub.setForeground(MUTED);

        searchField = new JTextField() {
            @Override protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                if (getText().isEmpty()) {
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                    g2.setColor(MUTED);
                    g2.setFont(getFont());
                    FontMetrics fm = g2.getFontMetrics();
                    g2.drawString("Search by title or author...", getInsets().left,
                            (getHeight() + fm.getAscent() - fm.getDescent()) / 2);
                    g2.dispose();
                }
            }
        };
        searchField.setFont(ui(Font.PLAIN, 16));
        searchField.setBorder(BorderFactory.createEmptyBorder(8, 16, 8, 8));
        searchField.setOpaque(false);
        searchField.addActionListener(e -> search());
        searchBtn = new RoundButton("Search", ACCENT, Color.WHITE);
        searchBtn.addActionListener(e -> search());
        RoundedPanel searchBox = new RoundedPanel(new BorderLayout(), Color.WHITE, 28);
        searchBox.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
        searchBox.add(searchField, BorderLayout.CENTER);
        searchBox.add(searchBtn, BorderLayout.EAST);

        JPanel header = new JPanel();
        header.setOpaque(false);
        header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));
        heading.setAlignmentX(Component.LEFT_ALIGNMENT);
        sub.setAlignmentX(Component.LEFT_ALIGNMENT);
        searchBox.setAlignmentX(Component.LEFT_ALIGNMENT);
        searchBox.setMaximumSize(new Dimension(Integer.MAX_VALUE, searchBox.getPreferredSize().height));
        header.add(heading);
        header.add(Box.createVerticalStrut(4));
        header.add(sub);
        header.add(Box.createVerticalStrut(16));
        header.add(searchBox);

        resultsList.setCellRenderer(new RowRenderer());
        resultsList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        resultsList.setBackground(BG);
        resultsList.setFixedCellHeight(86);
        resultsList.setHint("Your search results will appear here.\nTry \"pride and prejudice\" or \"Jane Austen\".");
        resultsList.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2) downloadSelected(); }
        });
        JScrollPane scroll = new JScrollPane(resultsList);
        scroll.setBorder(null);
        scroll.getViewport().setBackground(BG);

        downloadBtn = new RoundButton("Download selected", ACCENT, Color.WHITE);
        downloadBtn.addActionListener(e -> downloadSelected());
        JPanel bottom = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        bottom.setOpaque(false);
        bottom.add(downloadBtn);

        page.add(header, BorderLayout.NORTH);
        page.add(scroll, BorderLayout.CENTER);
        page.add(bottom, BorderLayout.SOUTH);
        return page;
    }

    private JPanel buildLibraryPage() {
        JPanel page = new JPanel(new BorderLayout(0, 14));
        page.setOpaque(false);
        page.setBorder(BorderFactory.createEmptyBorder(24, 32, 16, 32));

        JLabel heading = new JLabel("My library");
        heading.setFont(ui(Font.BOLD, 26));
        heading.setForeground(TEXT);
        libraryCount.setFont(ui(Font.PLAIN, 14));
        libraryCount.setForeground(MUTED);
        JPanel titles = new JPanel(new GridLayout(2, 1, 0, 4));
        titles.setOpaque(false);
        titles.add(heading);
        titles.add(libraryCount);
        continueBtn = new RoundButton("Continue reading", ACCENT, Color.WHITE);
        continueBtn.setVisible(false);
        continueBtn.addActionListener(e -> { if (continueBook != null) loadBook(continueBook); });
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        header.add(titles, BorderLayout.WEST);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        right.setOpaque(false);
        right.add(continueBtn);
        header.add(right, BorderLayout.CENTER);

        libraryList.setCellRenderer(new TileRenderer());
        libraryList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        libraryList.setLayoutOrientation(JList.HORIZONTAL_WRAP);
        libraryList.setVisibleRowCount(-1);
        libraryList.setFixedCellWidth(176);
        libraryList.setFixedCellHeight(256);
        libraryList.setBackground(BG);
        libraryList.setHint("Your library is empty.\nDownload a book from Discover to start reading.");
        libraryList.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2) openSelected(); }
        });
        JScrollPane scroll = new JScrollPane(libraryList);
        scroll.setBorder(null);
        scroll.getViewport().setBackground(BG);

        readBtn = new RoundButton("Read", ACCENT, Color.WHITE);
        removeBtn = new RoundButton("Remove", DANGER, Color.WHITE);
        readBtn.addActionListener(e -> openSelected());
        removeBtn.addActionListener(e -> deleteSelected());
        JPanel bottom = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        bottom.setOpaque(false);
        bottom.add(readBtn);
        bottom.add(removeBtn);

        page.add(header, BorderLayout.NORTH);
        page.add(scroll, BorderLayout.CENTER);
        page.add(bottom, BorderLayout.SOUTH);
        return page;
    }

    private JPanel buildReaderPage() {
        readerPage = new JPanel(new BorderLayout());

        // top toolbar
        readerBar = new JPanel(new BorderLayout(12, 0));
        readerBar.setBorder(BorderFactory.createEmptyBorder(10, 20, 10, 20));
        backBtn = new RoundButton("\u2190  Library", ACCENT, Color.WHITE);
        backBtn.addActionListener(e -> showHome());
        readerTitle = new JLabel("", SwingConstants.CENTER);
        readerTitle.setFont(ui(Font.BOLD, 15));
        themeBtn = new RoundButton("Light", THEME_BTN[0], THEME_TEXT[0]);
        smallerBtn = new RoundButton("A-", THEME_BTN[0], THEME_TEXT[0]);
        biggerBtn = new RoundButton("A+", THEME_BTN[0], THEME_TEXT[0]);
        themeBtn.addActionListener(e -> { settings.setTheme(settings.getTheme() + 1); applyTheme(); });
        smallerBtn.addActionListener(e -> changeFont(-2));
        biggerBtn.addActionListener(e -> changeFont(2));
        JPanel tools = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        tools.setOpaque(false);
        tools.add(themeBtn);
        tools.add(smallerBtn);
        tools.add(biggerBtn);
        readerBar.add(backBtn, BorderLayout.WEST);
        readerBar.add(readerTitle, BorderLayout.CENTER);
        readerBar.add(tools, BorderLayout.EAST);

        // text
        textArea.setEditable(false);
        textArea.setLineWrap(true);
        textArea.setWrapStyleWord(true);
        textArea.setFont(new Font("Georgia", Font.PLAIN, settings.getFontSize()));
        textArea.setMargin(new Insets(32, 60, 40, 60));
        readerScroll = new JScrollPane(textArea);
        readerScroll.setBorder(null);
        readerScroll.getVerticalScrollBar().setUnitIncrement(18);
        readerScroll.addComponentListener(new ComponentAdapter() {
            @Override public void componentResized(ComponentEvent e) {      // keep a comfortable reading width
                int side = Math.max(32, (readerScroll.getWidth() - 760) / 2);
                textArea.setMargin(new Insets(32, side, 40, side));
            }
        });

        // footer
        readerFooter = new JPanel(new BorderLayout(16, 0));
        readerFooter.setBorder(BorderFactory.createEmptyBorder(10, 20, 12, 20));
        prevBtn = new RoundButton("\u2039", THEME_BTN[0], THEME_TEXT[0]);
        nextBtn = new RoundButton("\u203A", THEME_BTN[0], THEME_TEXT[0]);
        prevBtn.setFont(ui(Font.BOLD, 22));
        nextBtn.setFont(ui(Font.BOLD, 22));
        prevBtn.addActionListener(e -> turnPage(-1));
        nextBtn.addActionListener(e -> turnPage(1));
        slider = new JSlider(0, 0, 0);
        slider.setFocusable(false);
        slider.addChangeListener(e -> {
            if (updatingSlider || pages.isEmpty()) return;
            pageIndex = slider.getValue();
            showPage(!slider.getValueIsAdjusting());      // save the bookmark only when the drag ends
        });
        pageLabel = new JLabel("", SwingConstants.CENTER);
        pageLabel.setFont(ui(Font.PLAIN, 12));
        JPanel middle = new JPanel(new BorderLayout(0, 2));
        middle.setOpaque(false);
        middle.add(slider, BorderLayout.CENTER);
        middle.add(pageLabel, BorderLayout.SOUTH);
        readerFooter.add(prevBtn, BorderLayout.WEST);
        readerFooter.add(middle, BorderLayout.CENTER);
        readerFooter.add(nextBtn, BorderLayout.EAST);

        readerPage.add(readerBar, BorderLayout.NORTH);
        readerPage.add(readerScroll, BorderLayout.CENTER);
        readerPage.add(readerFooter, BorderLayout.SOUTH);

        installReaderKeys(readerPage, JComponent.WHEN_IN_FOCUSED_WINDOW);
        installReaderKeys(textArea, JComponent.WHEN_FOCUSED);
        return readerPage;
    }

    /** Left / Right arrows turn pages, Esc goes back to the library. */
    private void installReaderKeys(JComponent c, int condition) {
        InputMap im = c.getInputMap(condition);
        ActionMap am = c.getActionMap();
        im.put(KeyStroke.getKeyStroke(KeyEvent.VK_RIGHT, 0), "nextPage");
        im.put(KeyStroke.getKeyStroke(KeyEvent.VK_LEFT, 0), "prevPage");
        im.put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "backHome");
        am.put("nextPage", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { turnPage(1); }
        });
        am.put("prevPage", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { turnPage(-1); }
        });
        am.put("backHome", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { showHome(); }
        });
    }

    private void applyTheme() {
        int t = Math.floorMod(settings.getTheme(), THEME_NAMES.length);
        Color page = THEME_PAGE[t], fg = THEME_TEXT[t], bar = THEME_BAR[t], btn = THEME_BTN[t];
        readerPage.setBackground(page);
        readerBar.setBackground(bar);
        readerFooter.setBackground(bar);
        textArea.setBackground(page);
        textArea.setForeground(fg);
        readerScroll.getViewport().setBackground(page);
        readerTitle.setForeground(fg);
        pageLabel.setForeground(fg);
        slider.setBackground(bar);
        for (RoundButton b : new RoundButton[]{themeBtn, smallerBtn, biggerBtn, prevBtn, nextBtn}) b.restyle(btn, fg);
        themeBtn.setText(THEME_NAMES[t]);
    }

    // ================================================================== navigation
    private void showTab(String name) {
        tabLayout.show(tabCards, name);
        discoverTab.setBase("discover".equals(name) ? ACCENT : BAR);
        libraryTab.setBase("library".equals(name) ? ACCENT : BAR);
    }

    private void showHome() {
        setTitle("Open Ebook Reader");
        rootLayout.show(root, "home");
    }

    private void showReader() {
        setTitle(currentBook.getTitle() + " - Open Ebook Reader");
        rootLayout.show(root, "reader");
        textArea.requestFocusInWindow();
    }

    // ================================================================== actions
    private void search() {
        String query = searchField.getText();
        searchBtn.setEnabled(false);
        setStatus("Searching for \"" + query.trim() + "\" ... (the first search may download the offline catalog, ~5 MB)");
        new SwingWorker<List<Book>, Void>() {      // network call runs off the GUI thread
            @Override protected List<Book> doInBackground() throws Exception { return client.search(query); }
            @Override protected void done() {
                try {
                    List<Book> found = get();
                    resultsModel.clear();
                    for (Book b : found) resultsModel.addElement(b);
                    if (found.isEmpty())
                        resultsList.setHint("No books matched \"" + query.trim() + "\".\nTry a different spelling or fewer words.");
                    setStatus(found.size() + " book(s) found.");
                    AppLogger.log("Search \"" + query + "\" -> " + found.size() + " results");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException e) {
                    showError(e.getCause().getMessage());
                } finally {
                    searchBtn.setEnabled(true);
                }
            }
        }.execute();
    }

    private void downloadSelected() {
        Book b = resultsList.getSelectedValue();
        if (b == null) { showError("Select a book from the search results first."); return; }
        try {
            if (db.isDownloaded(b.getId())) { setStatus("\"" + b.getTitle() + "\" is already in your library."); return; }
        } catch (EbookException e) { showError(e.getMessage()); return; }
        if (downloads.submit(b)) setStatus("Queued: " + b.getTitle());
        else setStatus("\"" + b.getTitle() + "\" is already being downloaded.");
    }

    private void openSelected() {
        Book b = libraryList.getSelectedValue();
        if (b == null) { showError("Select a book from your library first."); return; }
        loadBook(b);
    }

    private void deleteSelected() {
        Book b = libraryList.getSelectedValue();
        if (b == null) { showError("Select a book from your library first."); return; }
        int ok = JOptionPane.showConfirmDialog(this, "Remove \"" + b.getTitle() + "\" from your library?",
                "Confirm", JOptionPane.YES_NO_OPTION);
        if (ok != JOptionPane.YES_OPTION) return;
        try {
            if (b.getFilePath() != null) Files.deleteIfExists(Paths.get(b.getFilePath()));
            db.deleteBook(b.getId());
            if (currentBook != null && currentBook.getId() == b.getId()) closeReader();
            refreshLibrary();
            AppLogger.log("Deleted: " + b.getTitle());
            setStatus("Removed.");
        } catch (Exception e) {
            showError("Could not remove the book: " + e.getMessage());
        }
    }

    private void loadBook(Book book) {
        setStatus("Opening \"" + book.getTitle() + "\" ...");
        new SwingWorker<List<String>, Void>() {     // reading a big file must not freeze the GUI
            @Override protected List<String> doInBackground() throws Exception {
                return BookReader.loadPages(Paths.get(book.getFilePath()));
            }
            @Override protected void done() {
                try {
                    pages = get();
                    currentBook = book;
                    int saved = db.getBookmark(book.getId());
                    pageIndex = Math.max(0, Math.min(saved, pages.size() - 1));
                    settings.setLastBookId(book.getId());
                    readerTitle.setText(book.getTitle());
                    showPage(false);
                    showReader();
                    setStatus("Opened: " + book.getTitle());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException e) {
                    showError(e.getCause().getMessage());
                } catch (EbookException e) {
                    showError(e.getMessage());
                }
            }
        }.execute();
    }

    private void showPage(boolean saveBookmark) {
        if (pages.isEmpty()) return;
        textArea.setText(pages.get(pageIndex));
        textArea.setCaretPosition(0);
        int pct = pages.size() > 1 ? pageIndex * 100 / (pages.size() - 1) : 100;
        pageLabel.setText("Page " + (pageIndex + 1) + " of " + pages.size() + "   \u00B7   " + pct + "%");
        updatingSlider = true;
        slider.setMaximum(Math.max(0, pages.size() - 1));
        slider.setValue(pageIndex);
        updatingSlider = false;
        if (saveBookmark) {
            try {
                db.saveBookmark(currentBook.getId(), pageIndex);
            } catch (EbookException e) {
                setStatus("Warning: " + e.getMessage());
            }
        }
    }

    private void turnPage(int delta) {
        if (pages.isEmpty()) return;
        int target = pageIndex + delta;
        if (target < 0 || target >= pages.size()) return;
        pageIndex = target;
        showPage(true);
    }

    private void changeFont(int delta) {
        settings.setFontSize(settings.getFontSize() + delta);
        textArea.setFont(new Font("Georgia", Font.PLAIN, settings.getFontSize()));
    }

    private void closeReader() {
        pages = new ArrayList<>();
        currentBook = null;
        textArea.setText("");
    }

    private void refreshLibrary() {
        try {
            List<Book> all = db.getAllBooks();
            libraryModel.clear();
            libraryIds.clear();
            continueBook = null;
            for (Book b : all) {
                libraryModel.addElement(b);
                libraryIds.add(b.getId());
                if (b.getId() == settings.getLastBookId()) continueBook = b;
            }
            libraryCount.setText(all.size() == 1 ? "1 book" : all.size() + " books");
            continueBtn.setVisible(continueBook != null);
            if (continueBook != null) continueBtn.setText("Continue: " + shorten(continueBook.getTitle(), 28));
            resultsList.repaint();
        } catch (EbookException e) {
            showError(e.getMessage());
        }
    }

    private void shutdown() {
        downloads.shutdown();
        db.close();
        try { settings.save(); } catch (EbookException e) { System.err.println(e.getMessage()); }
        AppLogger.log("Application closed");
        AppLogger.stop();
        dispose();
        System.exit(0);
    }

    // ================================================================== helpers
    private void setStatus(String text) { status.setText(text); }

    private void showError(String message) {
        setStatus("Error: " + message);
        JOptionPane.showMessageDialog(this, message, "Problem", JOptionPane.WARNING_MESSAGE);
    }

    private static Font ui(int style, int size) { return new Font("Segoe UI", style, size); }

    private static String shorten(String s, int max) { return s.length() <= max ? s : s.substring(0, max - 3) + "..."; }

    private static Color coverColor(Book b) { return COVERS[(b.getTitle().hashCode() & 0x7fffffff) % COVERS.length]; }

    private static Color hoverOf(Color c) {
        float[] hsb = Color.RGBtoHSB(c.getRed(), c.getGreen(), c.getBlue(), null);
        return hsb[2] < 0.4f ? c.brighter().brighter() : c.darker();
    }

    private static void drawWrapped(Graphics2D g2, String text, int x, int y, int maxW, int maxLines) {
        FontMetrics fm = g2.getFontMetrics();
        List<String> lines = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String w : text.split("\\s+")) {
            String t = cur.length() == 0 ? w : cur + " " + w;
            if (fm.stringWidth(t) > maxW && cur.length() > 0) { lines.add(cur.toString()); cur = new StringBuilder(w); }
            else cur = new StringBuilder(t);
        }
        if (cur.length() > 0) lines.add(cur.toString());
        for (int i = 0; i < lines.size() && i < maxLines; i++) {
            String s = lines.get(i);
            if (i == maxLines - 1 && lines.size() > maxLines) s += "...";
            g2.drawString(s, x, y);
            y += fm.getHeight();
        }
    }

    // ================================================================== custom components
    /** Flat rounded button with hover effect. */
    private static class RoundButton extends JButton {
        private Color base, hover;
        private boolean over;

        RoundButton(String text, Color bg, Color fg) {
            super(text);
            base = bg;
            hover = hoverOf(bg);
            setForeground(fg);
            setFont(ui(Font.BOLD, 13));
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setBorder(BorderFactory.createEmptyBorder(9, 18, 9, 18));
            addMouseListener(new MouseAdapter() {
                @Override public void mouseEntered(MouseEvent e) { over = true; repaint(); }
                @Override public void mouseExited(MouseEvent e) { over = false; repaint(); }
            });
        }

        void setBase(Color c) { base = c; hover = hoverOf(c); repaint(); }

        void restyle(Color bg, Color fg) { setForeground(fg); setBase(bg); }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(!isEnabled() ? new Color(0xC7CBD3) : (over ? hover : base));
            g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), 14, 14));
            g2.dispose();
            super.paintComponent(g);
        }
    }

    /** Panel with rounded corners, a fill colour and an optional highlight ring. */
    private static class RoundedPanel extends JPanel {
        private Color fill;
        private boolean ring;
        private final int arc;

        RoundedPanel(LayoutManager lm, Color fill, int arc) {
            super(lm);
            this.fill = fill;
            this.arc = arc;
            setOpaque(false);
        }

        void setStyle(Color fill, boolean ring) { this.fill = fill; this.ring = ring; }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            RoundRectangle2D.Float shape = new RoundRectangle2D.Float(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
            g2.setColor(fill);
            g2.fill(shape);
            g2.setColor(ring ? ACCENT : LINE);
            g2.setStroke(new BasicStroke(ring ? 2f : 1f));
            g2.draw(shape);
            g2.dispose();
            super.paintComponent(g);
        }
    }

    /** A JList that shows a friendly hint in the middle when it is empty. */
    private static class HintList extends JList<Book> {
        private String hint = "";

        HintList(DefaultListModel<Book> model) { super(model); }

        void setHint(String hint) { this.hint = hint; repaint(); }

        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (getModel().getSize() == 0 && !hint.isEmpty()) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g2.setColor(MUTED);
                g2.setFont(ui(Font.PLAIN, 14));
                FontMetrics fm = g2.getFontMetrics();
                String[] lines = hint.split("\n");
                int y = (getHeight() - lines.length * fm.getHeight()) / 2 + fm.getAscent();
                for (String l : lines) {
                    g2.drawString(l, (getWidth() - fm.stringWidth(l)) / 2, y);
                    y += fm.getHeight();
                }
                g2.dispose();
            }
        }
    }

    /** Coloured "book cover": big title version for tiles, small initial for list rows. */
    private static class CoverIcon extends JComponent {
        private final boolean big;
        private Book book;

        CoverIcon(boolean big) { this.big = big; }

        void setBook(Book b) { book = b; }

        @Override protected void paintComponent(Graphics g) {
            if (book == null) return;
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            g2.setColor(coverColor(book));
            g2.fill(new RoundRectangle2D.Float(0, 0, w, h, big ? 14 : 10, big ? 14 : 10));
            g2.setColor(new Color(255, 255, 255, 45));
            g2.fillRect(big ? 12 : 7, 0, big ? 4 : 3, h);      // book spine
            g2.setColor(Color.WHITE);
            if (big) {
                g2.setFont(ui(Font.BOLD, 15));
                drawWrapped(g2, book.getTitle(), 24, 30, w - 40, 7);
            } else {
                String letter = "?";
                for (char ch : book.getTitle().toCharArray()) {
                    if (Character.isLetter(ch)) { letter = String.valueOf(Character.toUpperCase(ch)); break; }
                }
                g2.setFont(ui(Font.BOLD, 22));
                FontMetrics fm = g2.getFontMetrics();
                g2.drawString(letter, (w - fm.stringWidth(letter)) / 2, (h + fm.getAscent() - fm.getDescent()) / 2);
            }
            g2.dispose();
        }
    }

    /** One search result row. */
    private class RowRenderer implements ListCellRenderer<Book> {
        private final JPanel outer = new JPanel(new BorderLayout());
        private final RoundedPanel card = new RoundedPanel(new BorderLayout(14, 0), Color.WHITE, 16);
        private final CoverIcon cover = new CoverIcon(false);
        private final JLabel title = new JLabel();
        private final JLabel author = new JLabel();
        private final JLabel badge = new JLabel();

        RowRenderer() {
            outer.setOpaque(false);
            outer.setBorder(BorderFactory.createEmptyBorder(4, 0, 4, 0));
            card.setBorder(BorderFactory.createEmptyBorder(10, 14, 10, 16));
            cover.setPreferredSize(new Dimension(44, 62));
            title.setFont(ui(Font.BOLD, 15));
            title.setForeground(TEXT);
            author.setFont(ui(Font.PLAIN, 13));
            author.setForeground(MUTED);
            badge.setFont(ui(Font.BOLD, 12));
            badge.setForeground(new Color(0x059669));
            JPanel text = new JPanel(new GridLayout(2, 1, 0, 2));
            text.setOpaque(false);
            text.add(title);
            text.add(author);
            card.add(cover, BorderLayout.WEST);
            card.add(text, BorderLayout.CENTER);
            card.add(badge, BorderLayout.EAST);
            outer.add(card);
        }

        @Override public Component getListCellRendererComponent(JList<? extends Book> list, Book b, int index,
                                                                boolean selected, boolean focus) {
            title.setText(b.getTitle());
            author.setText(b.getAuthor());
            cover.setBook(b);
            badge.setText(libraryIds.contains(b.getId()) ? "\u2713 In library" : "");
            card.setStyle(selected ? new Color(0xE6ECFF) : Color.WHITE, selected);
            return outer;
        }
    }

    /** One library tile (cover + author). */
    private class TileRenderer implements ListCellRenderer<Book> {
        private final JPanel outer = new JPanel(new BorderLayout());
        private final RoundedPanel card = new RoundedPanel(new BorderLayout(0, 8), Color.WHITE, 16);
        private final CoverIcon cover = new CoverIcon(true);
        private final JLabel author = new JLabel("", SwingConstants.CENTER);

        TileRenderer() {
            outer.setOpaque(false);
            outer.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
            card.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
            author.setFont(ui(Font.PLAIN, 12));
            author.setForeground(MUTED);
            card.add(cover, BorderLayout.CENTER);
            card.add(author, BorderLayout.SOUTH);
            outer.add(card);
        }

        @Override public Component getListCellRendererComponent(JList<? extends Book> list, Book b, int index,
                                                                boolean selected, boolean focus) {
            cover.setBook(b);
            author.setText(b.getAuthor());
            card.setStyle(selected ? new Color(0xE6ECFF) : Color.WHITE, selected);
            return outer;
        }
    }

    /** Receives events from the download worker threads and moves them to the GUI thread. */
    private class DownloadListener implements DownloadManager.Listener {
        @Override public void onStart(Book b) {
            SwingUtilities.invokeLater(() -> { setStatus("Downloading: " + b.getTitle()); progress.setValue(0); });
        }
        @Override public void onProgress(Book b, int pct) {
            SwingUtilities.invokeLater(() -> {
                progress.setIndeterminate(pct < 0);
                if (pct >= 0) {
                    progress.setValue(pct);
                    setStatus("Downloading: " + b.getTitle() + "  " + pct + "%");
                }
            });
        }
        @Override public void onDone(Book b) {
            SwingUtilities.invokeLater(() -> {
                progress.setIndeterminate(false);
                progress.setValue(100);
                setStatus("Downloaded: " + b.getTitle() + "  -  find it in My library.");
                refreshLibrary();
            });
        }
        @Override public void onError(Book b, String message) {
            SwingUtilities.invokeLater(() -> {
                progress.setIndeterminate(false);
                progress.setValue(0);
                showError(b.getTitle() + ": " + message);
            });
        }
    }

    public static void main(String[] args) {
        AppLogger.start(Paths.get("data", "app.log"));
        AppLogger.log("Application started");
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) { /* keep the default look */ }
        SwingUtilities.invokeLater(() -> {
            try {
                new ReaderApp().setVisible(true);
            } catch (EbookException e) {
                JOptionPane.showMessageDialog(null, e.getMessage(), "Cannot start", JOptionPane.ERROR_MESSAGE);
                System.exit(1);
            }
        });
    }
}
