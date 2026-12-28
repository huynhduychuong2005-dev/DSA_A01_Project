package ui;

import index.InvertedIndex;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableModel;
import model.Document;
import model.QueryStats;
import model.SearchResult;
import search.PrefixTrie;
import search.QueryEngine;
import search.RankingPolicy;
import search.SearchEngine;
import search.SnippetHighlighter;

public final class SearchFrame extends JFrame {

    private final InvertedIndex index;
    private final PrefixTrie trie;
    private final SearchEngine engine;

    private final JTextField searchField = new JTextField(28);
    private final JSpinner topKSpinner = new JSpinner(new SpinnerNumberModel(10, 1, 100, 1));
    private final JCheckBox livePrefixCheck = new JCheckBox("Live Prefix Expand", true);

    private final DefaultListModel<String> suggestionModel = new DefaultListModel<>();
    private final JList<String> suggestionList = new JList<>(suggestionModel);

    private final DefaultTableModel resultTableModel = new DefaultTableModel(
            new Object[]{"#", "ID", "Title", "Score", "Matched Fields", "Snippet"}, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final JTable resultTable = new JTable(resultTableModel) {
        @Override
        public String getToolTipText(MouseEvent e) {
            int row = rowAtPoint(e.getPoint());
            int col = columnAtPoint(e.getPoint());
            if (row < 0 || col < 0) {
                return null;
            }
            Object val = getValueAt(row, col);
            if (val == null) {
                return null;
            }
            String text = val.toString();
            return text.isBlank() ? null : text;
        }
    };

    private final JButton loadFileBtn = new JButton("Load Dataset (JSONL/CSV)...");
    private final JButton loadDefaultTrainBtn = new JButton("Load data/train.jsonl");
    private final JButton resetDemoBtn = new JButton("Reset Demo Sample");
    private final JButton clearQueryBtn = new JButton("Clear");
    private final JButton addBtn = new JButton("Add");
    private final JButton updateBtn = new JButton("Update");
    private final JButton deleteBtn = new JButton("Delete");
    private final JButton clearFormBtn = new JButton("Clear Form");

    private final JTextField docIdField = new JTextField(14);
    private final JTextArea docTitleArea = new JTextArea(2, 22);
    private final JTextArea docDescArea = new JTextArea(3, 22);
    private final JTextArea docContentArea = new JTextArea(6, 22);
    private JScrollPane docTitleScroll;
    private JScrollPane docDescScroll;
    private JScrollPane docContentScroll;

    private final JLabel statusLabel = new JLabel("Ready | Indexed: 0 docs | Terms: 0");
    private final JLabel indexSizeLabel = new JLabel("Index Size: 0 docs | 0 terms");
    private final JLabel metricsLabel = new JLabel("Latency: 0.000 ms | Posting Visits: 0 | Expanded: 0 | Matches: 0");

    private List<SearchResult> currentResults = List.of();
    private boolean suppressLiveSearch = false;

    private final JComboBox<String> loadLimitCombo = new JComboBox<>(
        new String[]{"10k", "100k", "150k", "All (OOM risk)"}
    );

    public SearchFrame() {
        super("DSA A01 - Full-Text Search & Live Autocomplete");
        this.index = new InvertedIndex();
        this.trie = new PrefixTrie();
        QueryEngine queryEngine = new QueryEngine(
                index,
                trie,
                new RankingPolicy(),
                new SnippetHighlighter()
        );
        this.engine = new SearchEngine(index, trie, queryEngine);

        initLayout();
        bindEvents();
        loadDemoRecords();
    }

    private void initLayout() {
    setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
    setPreferredSize(new Dimension(1280, 780));
    setLayout(new BorderLayout(10, 10));

    // ===== Font chung =====
    Font uiFont = new Font("Segoe UI", Font.PLAIN, 13);
    Font titleFont = new Font("Segoe UI", Font.BOLD, 13);
    Font monoFont = new Font("JetBrains Mono", Font.PLAIN, 12);
    if (monoFont.getFamily().equals("Dialog")) {
        monoFont = new Font(Font.MONOSPACED, Font.PLAIN, 12);
    }

    // ===== TOP PANEL =====
    JPanel topPanel = new JPanel(new BorderLayout(8, 6));
    topPanel.setBorder(BorderFactory.createEmptyBorder(12, 14, 6, 14));

    // Dataset buttons
    JPanel datasetBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
    datasetBar.add(loadFileBtn);
    datasetBar.add(loadDefaultTrainBtn);
    datasetBar.add(resetDemoBtn);

    loadLimitCombo.setSelectedItem("100k");
    loadLimitCombo.setToolTipText("4GB -> ~100k | 6GB + compact headers -> ~150k");
    datasetBar.add(new JLabel("Limit:"));
    datasetBar.add(loadLimitCombo);

    // Query bar
    JPanel queryBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 6));
    JLabel queryLabel = new JLabel("Query:");
    queryLabel.setFont(titleFont);
    searchField.setFont(new Font("Segoe UI", Font.PLAIN, 15));
    searchField.setPreferredSize(new Dimension(320, 32));

    queryBar.add(queryLabel);
    queryBar.add(searchField);
    queryBar.add(new JLabel("Top-K:"));
    queryBar.add(topKSpinner);
    queryBar.add(livePrefixCheck);

    queryBar.add(clearQueryBtn);

    topPanel.add(datasetBar, BorderLayout.NORTH);
    topPanel.add(queryBar, BorderLayout.CENTER);
    add(topPanel, BorderLayout.NORTH);

    // ===== LEFT PANEL (Suggestions + Results) =====
    JPanel leftPanel = new JPanel(new BorderLayout(8, 8));
    leftPanel.setBorder(BorderFactory.createEmptyBorder(4, 14, 4, 6));

    // Autocomplete
    JPanel suggestionPanel = new JPanel(new BorderLayout(4, 4));
    suggestionPanel.setBorder(BorderFactory.createTitledBorder(
            BorderFactory.createEtchedBorder(), "Autocomplete Suggestions (Double-click to apply)"));
    suggestionList.setFont(uiFont);
    suggestionList.setVisibleRowCount(5);
    suggestionPanel.add(new JScrollPane(suggestionList), BorderLayout.CENTER);
    suggestionPanel.setPreferredSize(new Dimension(0, 110));

    // Results table
    JPanel tablePanel = new JPanel(new BorderLayout(4, 4));
    tablePanel.setBorder(BorderFactory.createTitledBorder(
            BorderFactory.createEtchedBorder(), "Top-K Search Results"));

    resultTable.setFont(uiFont);
    resultTable.setRowHeight(28);
    resultTable.setShowGrid(true);
    resultTable.setIntercellSpacing(new Dimension(0, 1));
    resultTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    resultTable.getTableHeader().setFont(titleFont);
    resultTable.getTableHeader().setReorderingAllowed(false);

    // Column widths
    resultTable.getColumnModel().getColumn(0).setPreferredWidth(35);
    resultTable.getColumnModel().getColumn(1).setPreferredWidth(85);
    resultTable.getColumnModel().getColumn(2).setPreferredWidth(230);
    resultTable.getColumnModel().getColumn(3).setPreferredWidth(70);
    resultTable.getColumnModel().getColumn(4).setPreferredWidth(155);
    resultTable.getColumnModel().getColumn(5).setPreferredWidth(290);

    tablePanel.add(new JScrollPane(resultTable), BorderLayout.CENTER);

    leftPanel.add(suggestionPanel, BorderLayout.NORTH);
    leftPanel.add(tablePanel, BorderLayout.CENTER);

    // ===== RIGHT PANEL (CRUD) =====
    JPanel rightPanel = new JPanel(new GridBagLayout());
    rightPanel.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createTitledBorder(
                    BorderFactory.createEtchedBorder(), "Document Inspector & Incremental CRUD"),
            BorderFactory.createEmptyBorder(10, 10, 10, 10)
    ));
    rightPanel.setPreferredSize(new Dimension(440, 500));

    GridBagConstraints gbc = new GridBagConstraints();
    gbc.insets = new Insets(4, 6, 4, 6);
    gbc.fill = GridBagConstraints.HORIZONTAL;
    gbc.anchor = GridBagConstraints.NORTHWEST;

    // Doc ID
    gbc.gridx = 0; gbc.gridy = 0; gbc.gridwidth = 1; gbc.weightx = 0; gbc.weighty = 0;
    gbc.anchor = GridBagConstraints.WEST;
    rightPanel.add(new JLabel("Doc ID:"), gbc);
    gbc.gridx = 1; gbc.weightx = 1.0;
    gbc.anchor = GridBagConstraints.NORTHWEST;
    docIdField.setFont(uiFont);
    rightPanel.add(docIdField, gbc);

    // Title
    gbc.gridx = 0; gbc.gridy = 1; gbc.gridwidth = 2; gbc.weightx = 1.0; gbc.weighty = 0;
    gbc.insets = new Insets(8, 6, 2, 6);
    rightPanel.add(new JLabel("Title:"), gbc);

    gbc.gridx = 0; gbc.gridy = 2; gbc.gridwidth = 2; gbc.weightx = 1.0; gbc.weighty = 0;
    gbc.insets = new Insets(0, 6, 4, 6);
    gbc.fill = GridBagConstraints.BOTH;
    docTitleArea.setFont(uiFont);
    docTitleArea.setLineWrap(true);
    docTitleArea.setWrapStyleWord(true);
    docTitleScroll = new JScrollPane(
            docTitleArea,
            JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
            JScrollPane.HORIZONTAL_SCROLLBAR_NEVER
    );
    docTitleScroll.setMinimumSize(new Dimension(120, 48));
    rightPanel.add(docTitleScroll, gbc);

    // Description
    gbc.gridx = 0; gbc.gridy = 3; gbc.gridwidth = 2; gbc.weightx = 1.0; gbc.weighty = 0;
    gbc.insets = new Insets(6, 6, 2, 6);
    gbc.fill = GridBagConstraints.HORIZONTAL;
    rightPanel.add(new JLabel("Description:"), gbc);

    gbc.gridx = 0; gbc.gridy = 4; gbc.gridwidth = 2; gbc.weightx = 1.0; gbc.weighty = 0;
    gbc.insets = new Insets(0, 6, 4, 6);
    gbc.fill = GridBagConstraints.BOTH;
    docDescArea.setFont(uiFont);
    docDescArea.setLineWrap(true);
    docDescArea.setWrapStyleWord(true);
    docDescScroll = new JScrollPane(
            docDescArea,
            JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
            JScrollPane.HORIZONTAL_SCROLLBAR_NEVER
    );
    docDescScroll.setMinimumSize(new Dimension(120, 64));
    rightPanel.add(docDescScroll, gbc);

    // Content
    gbc.gridx = 0; gbc.gridy = 5; gbc.gridwidth = 2; gbc.weightx = 1.0; gbc.weighty = 0;
    gbc.insets = new Insets(6, 6, 2, 6);
    gbc.fill = GridBagConstraints.HORIZONTAL;
    rightPanel.add(new JLabel("Content (Body):"), gbc);

    gbc.gridx = 0; gbc.gridy = 6; gbc.gridwidth = 2;
    gbc.weightx = 1.0; gbc.weighty = 1.0;
    gbc.insets = new Insets(0, 6, 6, 6);
    gbc.fill = GridBagConstraints.BOTH;
    docContentArea.setFont(uiFont);
    docContentArea.setLineWrap(true);
    docContentArea.setWrapStyleWord(true);
    docContentScroll = new JScrollPane(
            docContentArea,
            JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
            JScrollPane.HORIZONTAL_SCROLLBAR_NEVER
    );
    rightPanel.add(docContentScroll, gbc);

    // CRUD Buttons
    JPanel crudButtonBar = new JPanel(new FlowLayout(FlowLayout.CENTER, 8, 6));
    crudButtonBar.add(addBtn);
    crudButtonBar.add(updateBtn);
    crudButtonBar.add(deleteBtn);
    crudButtonBar.add(clearFormBtn);

    gbc.gridx = 0; gbc.gridy = 7; gbc.gridwidth = 2;
    gbc.insets = new Insets(4, 6, 4, 6);
    gbc.weighty = 0; gbc.fill = GridBagConstraints.HORIZONTAL;
    rightPanel.add(crudButtonBar, gbc);

    // ===== SPLIT PANE =====
    JSplitPane splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, leftPanel, rightPanel);
    splitPane.setResizeWeight(0.64);
    splitPane.setBorder(null);
    add(splitPane, BorderLayout.CENTER);

    // ===== BOTTOM STATUS BAR =====
    JPanel bottomBar = new JPanel(new BorderLayout(12, 4));
    bottomBar.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1, 0, 0, 0, new java.awt.Color(200, 200, 200)),
            BorderFactory.createEmptyBorder(8, 14, 10, 14)
    ));

    statusLabel.setFont(new Font("Segoe UI", Font.BOLD, 12));
    indexSizeLabel.setFont(new Font("Segoe UI", Font.PLAIN, 12));
    metricsLabel.setFont(monoFont);
    bottomBar.add(statusLabel, BorderLayout.WEST);
    bottomBar.add(indexSizeLabel, BorderLayout.CENTER);
    bottomBar.add(metricsLabel, BorderLayout.EAST);
    add(bottomBar, BorderLayout.SOUTH);

    // ===== Gắn sự kiện nút (giữ nguyên như cũ) =====
    loadFileBtn.addActionListener(e -> chooseAndLoadDataset());
    loadDefaultTrainBtn.addActionListener(e -> loadDatasetAsync(Paths.get("data", "train.jsonl"), getSelectedLoadLimit()));
    resetDemoBtn.addActionListener(e -> loadDemoRecords());
    clearQueryBtn.addActionListener(e -> {
        searchField.setText("");
        searchField.requestFocusInWindow();
    });

    addBtn.addActionListener(e -> handleAddDocument());
    updateBtn.addActionListener(e -> handleUpdateDocument());
    deleteBtn.addActionListener(e -> handleDeleteDocument());
    clearFormBtn.addActionListener(e -> clearEditorForm());

    pack();
    setLocationRelativeTo(null);
}

    private void bindEvents() {
        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                onQueryChanged();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                onQueryChanged();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                onQueryChanged();
            }
        });

        topKSpinner.addChangeListener(e -> executeSearch());
        livePrefixCheck.addActionListener(e -> executeSearch());

        suggestionList.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (!searchField.isEnabled()) {
                    return;
                }
                if (e.getClickCount() == 2) {
                    String selected = suggestionList.getSelectedValue();
                    if (selected != null && !selected.isBlank()) {
                        applySuggestion(selected);
                    }
                }
            }
        });

        resultTable.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                int row = resultTable.getSelectedRow();
                if (row >= 0 && row < currentResults.size()) {
                    String docId = currentResults.get(row).getDocumentId();
                    Document doc = index.getDocument(docId);
                    if (doc != null) {
                        populateEditorForm(doc);
                    }
                }
            }
        });
    }

    private void onQueryChanged() {
        if (!suppressLiveSearch) {
            executeSearch();
        }
    }

    private void executeSearch() {
        String rawQuery = searchField.getText();
        int topK = (Integer) topKSpinner.getValue();
        boolean expandLast = livePrefixCheck.isSelected();

        updateSuggestions(rawQuery);

        SearchEngine.SearchResponse response = engine.search(rawQuery, topK, expandLast);
        currentResults = response.results();
        refreshResultTable(currentResults);

        QueryStats stats = response.stats();
        if (stats != null) {
            metricsLabel.setText(String.format(
                    Locale.ROOT,
                    "Latency: %.3f ms | Posting Visits: %d | Expanded: %d | Matches: %d",
                    stats.getLatencyMillis(),
                    stats.getPostingVisits(),
                    stats.getExpandedTerms(),
                    stats.getTotalMatches()
            ));
        }
        statusLabel.setText(formatIndexStatus("Ready"));
    }

    private String formatIndexStatus(String prefix) {
        indexSizeLabel.setText("Index Size: " + engine.getIndexedDocumentCount()
                + " docs | " + engine.getIndexedTermCount() + " terms");
        return prefix + " | Indexed: " + engine.getIndexedDocumentCount()
                + " docs | Terms: " + engine.getIndexedTermCount();
    }

    private void updateSuggestions(String rawQuery) {
        suggestionModel.clear();
        if (rawQuery == null || rawQuery.isBlank()) {
            return;
        }
        String trimmed = rawQuery.trim();
        int lastSpace = trimmed.lastIndexOf(' ');
        String lastToken = lastSpace >= 0 ? trimmed.substring(lastSpace + 1) : trimmed;
        if (lastToken.isBlank()) {
            return;
        }
        List<String> suggestions = engine.suggest(lastToken, 8);
        for (String s : suggestions) {
            suggestionModel.addElement(s);
        }
    }

    private void applySuggestion(String chosenWord) {
        String raw = searchField.getText();
        int lastSpace = raw.lastIndexOf(' ');
        String nextQuery = lastSpace >= 0
                ? raw.substring(0, lastSpace + 1) + chosenWord + " "
                : chosenWord + " ";
        suppressLiveSearch = true;
        searchField.setText(nextQuery);
        suppressLiveSearch = false;
        executeSearch();
        searchField.requestFocusInWindow();
    }

    private void refreshResultTable(List<SearchResult> results) {
        resultTableModel.setRowCount(0);
        for (int i = 0; i < results.size(); i++) {
            SearchResult r = results.get(i);
            resultTableModel.addRow(new Object[]{
                    i + 1,
                    r.getDocumentId(),
                    r.getTitle(),
                    String.format(Locale.ROOT, "%.4f", r.getScore()),
                    String.join(", ", r.getMatchedFields()),
                    r.getSnippet()
            });
        }
    }

    private void handleAddDocument() {
        try {
            Document doc = readDocumentFromForm();
            boolean added = engine.addDocument(doc);
            if (!added) {
                JOptionPane.showMessageDialog(
                        this,
                        "Document ID already exists: " + doc.getId() + ". Use Update instead.",
                        "Duplicate ID",
                        JOptionPane.WARNING_MESSAGE
                );
                return;
            }
            executeSearch();
            statusLabel.setText(formatIndexStatus("Added '" + doc.getId() + "'"));
        } catch (IllegalArgumentException ex) {
            JOptionPane.showMessageDialog(this, ex.getMessage(), "Invalid Input", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void handleUpdateDocument() {
        try {
            Document doc = readDocumentFromForm();
            boolean updated = engine.updateDocument(doc);
            if (!updated) {
                JOptionPane.showMessageDialog(
                        this,
                        "Document ID not found: " + doc.getId() + ". Use Add first.",
                        "Not Found",
                        JOptionPane.WARNING_MESSAGE
                );
                return;
            }
            executeSearch();
            statusLabel.setText(formatIndexStatus("Updated '" + doc.getId() + "'"));
        } catch (IllegalArgumentException ex) {
            JOptionPane.showMessageDialog(this, ex.getMessage(), "Invalid Input", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void handleDeleteDocument() {
        String id = docIdField.getText();
        if (id == null || id.isBlank()) {
            JOptionPane.showMessageDialog(this, "Enter or select a Document ID to delete.", "Missing ID", JOptionPane.WARNING_MESSAGE);
            return;
        }
        String trimmedId = id.trim();
        boolean deleted = engine.deleteDocument(trimmedId);
        if (!deleted) {
            JOptionPane.showMessageDialog(this, "Document ID not found: " + trimmedId, "Not Found", JOptionPane.WARNING_MESSAGE);
            return;
        }
        clearEditorForm();
        executeSearch();
        statusLabel.setText(formatIndexStatus("Deleted '" + trimmedId + "'"));
    }

    private Document readDocumentFromForm() {
        String id = docIdField.getText();
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Document ID must not be blank.");
        }
        return new Document(
                id.trim(),
                docTitleArea.getText(),
                docDescArea.getText(),
                docContentArea.getText()
        );
    }

    private void populateEditorForm(Document doc) {
        docIdField.setText(doc.getId());
        docIdField.setCaretPosition(0);

        docTitleArea.setText(doc.getTitle());
        docTitleArea.setCaretPosition(0);

        docDescArea.setText(doc.getDescription());
        docDescArea.setCaretPosition(0);

        docContentArea.setText(doc.getContent());
        docContentArea.setCaretPosition(0);

        SwingUtilities.invokeLater(() -> {
            resetScrollTop(docTitleScroll, docTitleArea);
            resetScrollTop(docDescScroll, docDescArea);
            resetScrollTop(docContentScroll, docContentArea);
        });
    }

    private static void resetScrollTop(JScrollPane scrollPane, JTextArea textArea) {
        if (scrollPane != null) {
            scrollPane.getVerticalScrollBar().setValue(0);
            scrollPane.getHorizontalScrollBar().setValue(0);
        }
        textArea.scrollRectToVisible(new Rectangle(0, 0, 1, 1));
    }

    private void clearEditorForm() {
        docIdField.setText("");
        docTitleArea.setText("");
        docDescArea.setText("");
        docContentArea.setText("");
    }

    private void setLoadControlsEnabled(boolean enabled) {
        loadFileBtn.setEnabled(enabled);
        loadDefaultTrainBtn.setEnabled(enabled);
        resetDemoBtn.setEnabled(enabled);
        loadLimitCombo.setEnabled(enabled);
        searchField.setEnabled(enabled);
        topKSpinner.setEnabled(enabled);
        livePrefixCheck.setEnabled(enabled);
        clearQueryBtn.setEnabled(enabled);
        addBtn.setEnabled(enabled);
        updateBtn.setEnabled(enabled);
        deleteBtn.setEnabled(enabled);
        clearFormBtn.setEnabled(enabled);
    }

    private void chooseAndLoadDataset() {
        JFileChooser chooser = new JFileChooser(new File("data"));
        int choice = chooser.showOpenDialog(this);
        if (choice == JFileChooser.APPROVE_OPTION && chooser.getSelectedFile() != null) {
            loadDatasetAsync(chooser.getSelectedFile().toPath(), getSelectedLoadLimit());
        }
    }

    private void loadDemoRecords() {
        index.clear();
        trie.clear();
        List<Document> demoDocs = new ArrayList<>();
        demoDocs.add(new Document(
                "demo-1",
                "Binary Search Algorithm",
                "Divide and conquer search on sorted arrays",
                "Binary search repeatedly divides the search interval in half in O(log n) time."
        ));
        demoDocs.add(new Document(
                "demo-2",
                "Binary Sea Simulation",
                "Coastal wave modeling dataset",
                "Binary sea sensor readings recorded across coastal body stations."
        ));
        demoDocs.add(new Document(
                "demo-3",
                "Inverted Index & Prefix Trie",
                "Core structures for full-text search",
                "Inverted index maps normalized tokens to postings while prefix trie powers live autocomplete."
        ));
        demoDocs.add(new Document(
                "demo-4",
                "Deep Sea Exploration",
                "Oceanography notes",
                "Autonomous underwater vehicles map deep sea terrain and temperature gradients."
        ));
        demoDocs.add(new Document(
                "demo-5",
                "Binary Tree Traversal",
                "Data structures fundamentals",
                "Inorder, preorder, and postorder traversal visit every node in a binary tree."
        ));
        for (Document doc : demoDocs) {
            engine.upsertDocument(doc);
        }
        executeSearch();
        statusLabel.setText(formatIndexStatus("Loaded demo sample"));
    }

    private int getSelectedLoadLimit() {
        Object selected = loadLimitCombo.getSelectedItem();
        if (selected == null) {
            return 100_000;
        }
        return switch (selected.toString()) {
            case "10k" -> 10_000;
            case "100k" -> 100_000;
            case "150k" -> 150_000;
            default -> Integer.MAX_VALUE;
        };
    }

    private void loadDatasetAsync(Path path, int maxDocs) {
        setLoadControlsEnabled(false);
        statusLabel.setText("Loading dataset: " + path + " (limit=" + (maxDocs == Integer.MAX_VALUE ? "ALL" : maxDocs) + ") ...");
        SwingWorker<Integer, Void> worker = new SwingWorker<>() {
            private long elapsedMs;
            private Throwable failure;

            @Override
            protected Integer doInBackground() {
                try {
                    index.clear();
                    trie.clear();
                    long start = System.nanoTime();
                    int count = engine.loadFromFile(path, maxDocs);
                    elapsedMs = (System.nanoTime() - start) / 1_000_000L;
                    return count;
                } catch (Throwable t) {
                    failure = t;
                    return -1;
                }
            }

            @Override
            protected void done() {
                setLoadControlsEnabled(true);
                if (failure != null) {
                    try {
                        index.clear();
                        trie.clear();
                    } catch (Throwable ignored) {
                    }
                    currentResults = List.of();
                    refreshResultTable(currentResults);
                    String msg = (failure instanceof OutOfMemoryError)
                        ? "OutOfMemoryError while loading dataset. Choose a smaller limit (e.g. 100k/150k) or increase -Xmx."
                        : "Failed to load dataset: " + failure.getMessage();
                    JOptionPane.showMessageDialog(SearchFrame.this, msg, "Load Error", JOptionPane.ERROR_MESSAGE);
                    statusLabel.setText(formatIndexStatus("Load failed"));
                    return;
                }
                try {
                    int loaded = get();
                    executeSearch();
                    statusLabel.setText(String.format(
                        Locale.ROOT,
                        "Loaded %d docs from %s in %d ms | Indexed: %d | Terms: %d",
                        loaded, path.getFileName(), elapsedMs,
                        engine.getIndexedDocumentCount(), engine.getIndexedTermCount()
                    ));
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(SearchFrame.this, "Failed to load dataset: " + ex.getMessage(), "Load Error", JOptionPane.ERROR_MESSAGE);
                }
            }
        };
        worker.execute();
    }
}  