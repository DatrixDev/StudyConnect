package com.studyconnect.client.view.document;

import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.common.dto.DocumentCommandDTO;
import com.studyconnect.common.dto.DocumentDTO;
import com.studyconnect.common.util.DocumentFormats;

import javax.swing.*;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.MatteBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.event.HierarchyEvent;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;


public class DocumentLibraryPanel extends JPanel {
    public static final int PAGE_SIZE = 20;

    
    public interface Actions {
        void search(DocumentCommandDTO query);
        void select(DocumentDTO document);
        void upload();
        void preview(DocumentDTO document);
        void download(DocumentDTO document);
        void edit(DocumentDTO document);
        void delete(DocumentDTO document);
        void report(DocumentDTO document);
        void cancelTransfer();
    }

    private static final String CARD_LIST = "list";
    private static final String CARD_LOADING = "loading";
    private static final String CARD_EMPTY = "empty";
    private static final String CARD_ERROR = "error";
    private static final String CARD_UNAVAILABLE = "unavailable";
    private static final String CARD_NO_GROUP = "no-group";
    private static final String[] SCOPES = {DocumentCommandDTO.SCOPE_ALL, DocumentCommandDTO.SCOPE_PUBLIC,
            DocumentCommandDTO.SCOPE_GROUPS, DocumentCommandDTO.SCOPE_MINE};

    private final boolean groupMode;
    private Actions actions;

    private final MainTheme.SearchField searchField = new MainTheme.SearchField("Tìm theo tiêu đề, mô tả, tên tệp...");
    private final JTextField subjectField = new JTextField();
    private final JComboBox<String> kindBox = new JComboBox<>();
    private final JComboBox<String> scopeBox = new JComboBox<>(
            new String[]{"Tất cả tài liệu", "Công khai", "Nhóm học tập của tôi", "Tôi tải lên"});
    private final JButton uploadButton = MainTheme.textButton("Tải tài liệu lên", true);
    private final JLabel formatsLabel = new JLabel();
    private JLabel titleLabel;
    private final Timer searchTimer;

    private final DefaultListModel<DocumentDTO> model = new DefaultListModel<>();
    private final JList<DocumentDTO> list = new JList<>(model);
    private final CardLayout listCards = new CardLayout();
    private final JPanel listHost = new JPanel(listCards);
    private final JLabel emptyLabel = new JLabel("", SwingConstants.CENTER);
    private final JLabel errorLabel = new JLabel("", SwingConstants.CENTER);
    private final JButton moreButton = MainTheme.textButton("Tải thêm", false);

    private final JPanel detail = new JPanel(new BorderLayout(0, 10));
    private final JLabel detailTitle = new JLabel();
    private final JLabel detailMeta = new JLabel();
    private final JTextArea detailDescription = new JTextArea();
    private final JLabel previewNote = new JLabel();
    private final JButton previewButton = MainTheme.textButton("Xem trước", false);
    private final JButton downloadButton = MainTheme.textButton("Tải về", true);
    private final JButton editButton = MainTheme.textButton("Sửa thông tin", false);
    private final JButton deleteButton = MainTheme.textButton("Xóa", false);
    private final JButton reportButton = MainTheme.textButton("Báo cáo", false);
    /** Chỉ hiện khi Server hỗ trợ Nexora AI có lịch sử (giao thức v3, V13). */
    private final JButton askButton = MainTheme.textButton("Hỏi Nexora", false);
    private java.util.function.Consumer<DocumentDTO> askNexora;
    /** "Học với Nexora": tóm tắt / tạo đề / tạo thẻ từ tài liệu (chỉ khi Server có tính năng học tập). */
    private final JButton learnButton = MainTheme.textButton("Học với Nexora", false);
    private java.util.function.BiConsumer<DocumentDTO, String> learnHandler;

    private final JPanel transferBar = new JPanel(new BorderLayout(8, 0));
    private final JLabel transferLabel = new JLabel(" ");
    private final JProgressBar transferProgress = new JProgressBar(0, 100);
    private final JButton cancelTransferButton = MainTheme.textButton("Hủy", false);

    private DocumentDTO selected;
    private long studyGroupId;
    private boolean hasMore;
    private boolean available = true;
    private boolean pendingRefresh;
    private boolean suppressSelection;
    private boolean transferring;

    public DocumentLibraryPanel(boolean groupMode) {
        super(new BorderLayout(0, 12));
        this.groupMode = groupMode;
        setBackground(MainTheme.BACKGROUND);
        setOpaque(!groupMode);
        setBorder(groupMode ? new EmptyBorder(8, 0, 0, 0) : new EmptyBorder(18, 22, 18, 22));
        searchTimer = new Timer(350, event -> fireSearch(0));
        searchTimer.setRepeats(false);
        kindBox.addItem("Mọi loại tệp");
        for (String kind : DocumentFormats.kinds()) kindBox.addItem(DocumentFormats.kindLabel(kind));

        add(createHeader(), BorderLayout.NORTH);
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, createListColumn(), createDetail());
        split.setResizeWeight(0.55);
        split.setBorder(null);
        split.setOpaque(false);
        split.setContinuousLayout(true);
        add(split, BorderLayout.CENTER);
        add(createTransferBar(), BorderLayout.SOUTH);
        showDetail(null);
        if (groupMode) listCards.show(listHost, CARD_NO_GROUP);

        addHierarchyListener(event -> {
            if ((event.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && isShowing() && pendingRefresh) {
                pendingRefresh = false;
                fireSearch(0);
            }
        });
    }

    public void setActions(Actions actions) {
        this.actions = actions;
    }

    public boolean isGroupMode() {
        return groupMode;
    }

    /** Đặt trong trang Tài liệu có tab: trang ngoài đã có tiêu đề và lề. */
    public void useEmbeddedLayout(boolean embedded) {
        if (groupMode) return;
        if (titleLabel != null) titleLabel.setVisible(!embedded);
        setOpaque(!embedded);
        setBorder(embedded ? new EmptyBorder(10, 0, 0, 0) : new EmptyBorder(18, 22, 18, 22));
        revalidate();
    }



    private JComponent createHeader() {
        JPanel header = new JPanel();
        header.setOpaque(false);
        header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));
        JPanel titleRow = new JPanel(new BorderLayout(12, 0));
        titleRow.setOpaque(false);
        titleRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        if (!groupMode) {
            JLabel title = new JLabel("Tài liệu học tập");
            title.setFont(MainTheme.font(Font.BOLD, 22));
            title.setForeground(MainTheme.TEXT);
            titleRow.add(title, BorderLayout.WEST);
            titleLabel = title;
        }
        formatsLabel.setForeground(MainTheme.MUTED);
        formatsLabel.setFont(MainTheme.font(Font.PLAIN, 12));
        titleRow.add(formatsLabel, groupMode ? BorderLayout.WEST : BorderLayout.CENTER);
        uploadButton.addActionListener(event -> { if (actions != null) actions.upload(); });
        titleRow.add(uploadButton, BorderLayout.EAST);
        header.add(titleRow);
        header.add(Box.createVerticalStrut(10));

        JPanel filters = new JPanel(new GridBagLayout());
        filters.setOpaque(false);
        filters.setAlignmentX(Component.LEFT_ALIGNMENT);
        filters.setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));
        GridBagConstraints c = new GridBagConstraints();
        c.fill = GridBagConstraints.BOTH;
        c.insets = new Insets(0, 0, 0, 8);
        c.weightx = 1;
        searchField.getAccessibleContext().setAccessibleName("Tìm tài liệu");
        filters.add(searchField, c);
        c.weightx = 0.4;
        subjectField.putClientProperty("JTextField.placeholderText", "Môn học");
        subjectField.setToolTipText("Lọc theo môn học (khớp một phần)");
        subjectField.getAccessibleContext().setAccessibleName("Lọc theo môn học");
        filters.add(subjectField, c);
        c.weightx = 0;
        filters.add(kindBox, c);
        if (!groupMode) {
            c.insets = new Insets(0, 0, 0, 0);
            filters.add(scopeBox, c);
        }
        DocumentListener typing = new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent event) { searchTimer.restart(); }
            @Override public void removeUpdate(DocumentEvent event) { searchTimer.restart(); }
            @Override public void changedUpdate(DocumentEvent event) { searchTimer.restart(); }
        };
        searchField.getDocument().addDocumentListener(typing);
        subjectField.getDocument().addDocumentListener(typing);
        kindBox.addActionListener(event -> fireSearch(0));
        scopeBox.addActionListener(event -> fireSearch(0));
        header.add(filters);
        return header;
    }

    
    public void setLimits(long maxBytes) {
        formatsLabel.setText("<html>Định dạng: " + String.join(", ", DocumentFormats.extensions())
                + (maxBytes > 0 ? " • Tối đa " + DocumentFormats.formatSize(maxBytes) + "/tệp" : "") + "</html>");
    }



    private JComponent createListColumn() {
        JPanel column = new JPanel(new BorderLayout(0, 6));
        column.setOpaque(false);
        column.setBorder(new EmptyBorder(0, 0, 0, 12));
        column.setMinimumSize(new Dimension(320, 0));
        list.setCellRenderer(new DocumentRenderer());
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.getAccessibleContext().setAccessibleName("Danh sách tài liệu");
        list.addListSelectionListener(event -> {
            if (event.getValueIsAdjusting() || suppressSelection) return;
            DocumentDTO document = list.getSelectedValue();
            showDetail(document);
            if (document != null && actions != null) actions.select(document);
        });
        JPanel listCard = new JPanel(new BorderLayout(0, 6));
        listCard.setOpaque(false);
        listCard.add(MainTheme.scrollPane(list), BorderLayout.CENTER);
        moreButton.setVisible(false);
        moreButton.addActionListener(event -> fireSearch(model.size()));
        listCard.add(moreButton, BorderLayout.SOUTH);
        listHost.setOpaque(false);
        listHost.add(listCard, CARD_LIST);
        listHost.add(centered(muted("Đang tải tài liệu...")), CARD_LOADING);
        emptyLabel.setForeground(MainTheme.MUTED);
        listHost.add(centered(emptyLabel), CARD_EMPTY);
        errorLabel.setForeground(MainTheme.DANGER);
        JPanel errorCard = new JPanel(new BorderLayout(0, 8));
        errorCard.setOpaque(false);
        errorCard.add(errorLabel, BorderLayout.CENTER);
        JButton retry = MainTheme.textButton("Thử lại", false);
        retry.addActionListener(event -> fireSearch(0));
        errorCard.add(retry, BorderLayout.SOUTH);
        listHost.add(centered(errorCard), CARD_ERROR);
        listHost.add(centered(muted("<html><center>Máy chủ chưa hỗ trợ thư viện tài liệu.<br>"
                + "Hãy cập nhật Server StudyConnect.</center></html>")), CARD_UNAVAILABLE);
        listHost.add(centered(muted("Chọn một nhóm học tập mà bạn là thành viên để xem tài liệu của nhóm.")),
                CARD_NO_GROUP);
        column.add(listHost, BorderLayout.CENTER);
        return column;
    }

    
    public void setStudyGroup(long studyGroupId) {
        if (!groupMode) return;
        boolean changed = this.studyGroupId != studyGroupId;
        this.studyGroupId = studyGroupId;
        if (studyGroupId <= 0) {
            model.clear();
            showDetail(null);
            listCards.show(listHost, CARD_NO_GROUP);
            uploadButton.setEnabled(false);
            return;
        }
        uploadButton.setEnabled(available && !transferring);
        if (changed) {
            model.clear();
            showDetail(null);
            requestRefresh();
        }
    }

    public long getStudyGroupId() {
        return studyGroupId;
    }

    
    public void requestRefresh() {
        if (isShowing()) {
            pendingRefresh = false;
            fireSearch(0);
        } else {
            pendingRefresh = true;
        }
    }

    public DocumentCommandDTO buildQuery(int offset) {
        String kind = kindBox.getSelectedIndex() <= 0 ? null
                : DocumentFormats.kinds().get(kindBox.getSelectedIndex() - 1);
        String scope = groupMode ? DocumentCommandDTO.SCOPE_GROUPS : SCOPES[Math.max(0, scopeBox.getSelectedIndex())];
        return DocumentCommandDTO.search(scope, groupMode ? studyGroupId : 0, blank(searchField.getText()),
                blank(subjectField.getText()), kind, offset, PAGE_SIZE);
    }

    private void fireSearch(int offset) {
        if (actions == null || !available) return;
        if (groupMode && studyGroupId <= 0) return;
        actions.search(buildQuery(offset));
    }

    public void setAvailable(boolean available) {
        this.available = available;
        uploadButton.setEnabled(available && !transferring && (!groupMode || studyGroupId > 0));
        searchField.setEnabled(available);
        subjectField.setEnabled(available);
        kindBox.setEnabled(available);
        scopeBox.setEnabled(available);
        if (!available) {
            model.clear();
            showDetail(null);
            listCards.show(listHost, CARD_UNAVAILABLE);
        }
    }

    public void setLoading(int offset) {
        if (offset == 0) listCards.show(listHost, CARD_LOADING);
        else moreButton.setEnabled(false);
    }

    public void setError(String message, int offset) {
        moreButton.setEnabled(true);
        if (offset > 0 && !model.isEmpty()) {
            showError(message);
            return;
        }
        errorLabel.setText("<html><center>" + escape(message) + "</center></html>");
        listCards.show(listHost, CARD_ERROR);
    }

    
    public void setDocuments(List<DocumentDTO> documents, int offset) {
        long selectedId = selected == null ? 0 : selected.getId();
        suppressSelection = true;
        try {
            if (offset == 0) model.clear();
            for (DocumentDTO document : documents) {
                int existing = indexOf(document.getId());
                if (existing >= 0) model.set(existing, document);
                else model.addElement(document);
            }
            int index = selectedId > 0 ? indexOf(selectedId) : -1;
            if (index >= 0) list.setSelectedIndex(index);
            else list.clearSelection();
        } finally {
            suppressSelection = false;
        }
        hasMore = documents.size() >= PAGE_SIZE;
        moreButton.setVisible(hasMore);
        moreButton.setEnabled(true);
        if (model.isEmpty()) {
            emptyLabel.setText(emptyText());
            listCards.show(listHost, CARD_EMPTY);
        } else {
            listCards.show(listHost, CARD_LIST);
        }
        if (offset == 0) {
            int index = selectedId > 0 ? indexOf(selectedId) : -1;
            showDetail(index >= 0 ? model.get(index) : null);
        }
    }

    private String emptyText() {
        boolean filtered = blank(searchField.getText()) != null || blank(subjectField.getText()) != null
                || kindBox.getSelectedIndex() > 0;
        if (filtered) return "Không có tài liệu nào khớp bộ lọc.";
        if (groupMode) return "Nhóm chưa có tài liệu. Hãy tải lên tài liệu đầu tiên.";
        return "Chưa có tài liệu nào bạn được xem.";
    }

    
    public void replaceDocument(DocumentDTO document) {
        int index = indexOf(document.getId());
        suppressSelection = true;
        try {
            if (index >= 0) model.set(index, document);
        } finally {
            suppressSelection = false;
        }
        if (selected != null && selected.getId() == document.getId()) showDetail(document);
    }

    
    public void removeDocument(long documentId) {
        int index = indexOf(documentId);
        if (index >= 0) model.remove(index);
        if (selected != null && selected.getId() == documentId) {
            list.clearSelection();
            showDetail(null);
        }
        if (model.isEmpty() && listHost.isShowing()) {
            emptyLabel.setText(emptyText());
            listCards.show(listHost, CARD_EMPTY);
        }
    }

    public List<DocumentDTO> getDocuments() {
        List<DocumentDTO> documents = new ArrayList<>();
        for (int i = 0; i < model.size(); i++) documents.add(model.get(i));
        return documents;
    }

    public boolean hasMore() {
        return hasMore;
    }

    private int indexOf(long documentId) {
        for (int i = 0; i < model.size(); i++) {
            if (model.get(i).getId() == documentId) return i;
        }
        return -1;
    }



    private JComponent createDetail() {
        detail.setOpaque(true);
        detail.setBackground(Color.WHITE);
        detail.setBorder(new CompoundBorder(new MatteBorder(1, 1, 1, 1, MainTheme.BORDER), new EmptyBorder(14, 16, 14, 16)));
        detail.setMinimumSize(new Dimension(280, 0));
        JPanel top = new JPanel();
        top.setOpaque(false);
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        detailTitle.setFont(MainTheme.font(Font.BOLD, 18));
        detailTitle.setForeground(MainTheme.TEXT);
        detailMeta.setFont(MainTheme.font(Font.PLAIN, 13));
        detailMeta.setForeground(MainTheme.MUTED);
        previewNote.setFont(MainTheme.font(Font.PLAIN, 12));
        previewNote.setForeground(MainTheme.MUTED);
        for (JComponent component : new JComponent[]{detailTitle, detailMeta, previewNote}) {
            component.setAlignmentX(Component.LEFT_ALIGNMENT);
            top.add(component);
            top.add(Box.createVerticalStrut(6));
        }
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        buttons.setOpaque(false);
        buttons.setAlignmentX(Component.LEFT_ALIGNMENT);
        previewButton.addActionListener(event -> run(Actions::preview));
        downloadButton.addActionListener(event -> run(Actions::download));
        editButton.addActionListener(event -> run(Actions::edit));
        deleteButton.addActionListener(event -> run(Actions::delete));
        reportButton.addActionListener(event -> run(Actions::report));
        askButton.addActionListener(event -> {
            if (askNexora != null && selected != null) askNexora.accept(selected);
        });
        askButton.setToolTipText("Mở cuộc trò chuyện mới với Nexora AI về tài liệu này");
        askButton.setVisible(false);
        JPopupMenu learnMenu = new JPopupMenu();
        for (String[] entry : new String[][]{{"Tóm tắt tài liệu", com.studyconnect.common.dto.LearningCommandDTO.KIND_SUMMARY},
                {"Tạo đề trắc nghiệm", com.studyconnect.common.dto.LearningCommandDTO.KIND_QUIZ},
                {"Tạo thẻ ghi nhớ", com.studyconnect.common.dto.LearningCommandDTO.KIND_FLASHCARD}}) {
            JMenuItem item = new JMenuItem(entry[0]);
            item.addActionListener(event -> {
                if (learnHandler != null && selected != null) learnHandler.accept(selected, entry[1]);
            });
            learnMenu.add(item);
        }
        learnButton.setToolTipText("Tóm tắt, tạo đề trắc nghiệm hoặc thẻ ghi nhớ từ tài liệu này");
        learnButton.addActionListener(event -> learnMenu.show(learnButton, 0, learnButton.getHeight()));
        learnButton.setVisible(false);
        deleteButton.setForeground(MainTheme.DANGER);
        for (JButton button : new JButton[]{downloadButton, previewButton, askButton, learnButton, editButton, deleteButton,
                reportButton}) {
            buttons.add(button);
        }
        top.add(buttons);
        detail.add(top, BorderLayout.NORTH);
        detailDescription.setEditable(false);
        detailDescription.setLineWrap(true);
        detailDescription.setWrapStyleWord(true);
        detailDescription.setOpaque(false);
        detailDescription.setFont(MainTheme.font(Font.PLAIN, 14));
        detailDescription.setForeground(MainTheme.TEXT);
        detailDescription.setBorder(null);
        JScrollPane description = MainTheme.scrollPane(detailDescription);
        description.setOpaque(false);
        description.getViewport().setOpaque(false);
        detail.add(description, BorderLayout.CENTER);
        return detail;
    }

    /** Bật nút "Hỏi Nexora" (null = ẩn, ví dụ Server cũ chưa có Nexora AI v3). */
    public void setAskNexoraHandler(java.util.function.Consumer<DocumentDTO> handler) {
        askNexora = handler;
        askButton.setVisible(handler != null && selected != null && DocumentDTO.ACTIVE.equals(selected.getStatus()));
    }

    JButton askButton() {
        return askButton;
    }

    /** Bật nút "Học với Nexora" (null = ẩn, ví dụ Server chưa có tính năng học tập). */
    public void setLearnHandler(java.util.function.BiConsumer<DocumentDTO, String> handler) {
        learnHandler = handler;
        learnButton.setVisible(handler != null && selected != null && DocumentDTO.ACTIVE.equals(selected.getStatus()));
    }

    JButton learnButton() {
        return learnButton;
    }

    JList<DocumentDTO> documentList() {
        return list;
    }

    private void run(java.util.function.BiConsumer<Actions, DocumentDTO> action) {
        if (actions != null && selected != null) action.accept(actions, selected);
    }

    private void showDetail(DocumentDTO document) {
        selected = document;
        boolean has = document != null;
        for (JButton button : new JButton[]{previewButton, downloadButton, editButton, deleteButton, reportButton}) {
            button.setVisible(has);
        }
        if (!has) {
            askButton.setVisible(false);
            learnButton.setVisible(false);
            detailTitle.setText("Chưa chọn tài liệu");
            detailMeta.setText("<html>Chọn một tài liệu để xem thông tin, xem trước hoặc tải về.</html>");
            previewNote.setText(" ");
            detailDescription.setText("");
            return;
        }
        askButton.setVisible(askNexora != null && DocumentDTO.ACTIVE.equals(document.getStatus()));
        learnButton.setVisible(learnHandler != null && DocumentDTO.ACTIVE.equals(document.getStatus()));
        detailTitle.setText("<html>" + escape(document.getTitle()) + "</html>");
        detailMeta.setText("<html>" + escape(metaText(document)) + "</html>");
        boolean previewable = document.isPreviewable();
        previewButton.setEnabled(previewable && !transferring);
        previewButton.setToolTipText(previewable ? null : "Định dạng này chưa hỗ trợ xem trước");
        previewNote.setText("<html>" + escape(previewNoteText(document)) + "</html>");
        downloadButton.setEnabled(!transferring);
        editButton.setVisible(document.isCanEdit());
        deleteButton.setVisible(document.isCanDelete());
        reportButton.setVisible(!document.isCanEdit());
        reportButton.setEnabled(!document.isReportedByMe());
        reportButton.setText(document.isReportedByMe() ? "Đã báo cáo" : "Báo cáo");
        String description = document.getDescription();
        detailDescription.setText(description == null || description.isBlank() ? "Không có mô tả." : description);
        detailDescription.setCaretPosition(0);
        detail.revalidate();
        detail.repaint();
    }

    public DocumentDTO getSelectedDocument() {
        return selected;
    }

    public static String metaText(DocumentDTO document) {
        StringBuilder text = new StringBuilder();
        text.append(DocumentFormats.kindLabel(document.getFileKind())).append(" • ")
                .append(DocumentFormats.formatSize(document.getSizeBytes())).append(" • ")
                .append(document.getOriginalName());
        if (document.getSubject() != null && !document.getSubject().isBlank()) {
            text.append("\nMôn học: ").append(document.getSubject());
        }
        text.append("\nNgười tải lên: ").append(document.getUploaderName() == null ? "" : document.getUploaderName())
                .append(" • ").append(formatTime(document.getCreatedAt()));
        text.append("\nChia sẻ: ").append(shareLabel(document)).append(" • ")
                .append(document.getDownloadCount()).append(" lượt tải");
        if (document.getViewCount() > 0) text.append(" • ").append(document.getViewCount()).append(" lượt xem");
        if (document.isHidden()) text.append("\nĐang bị quản trị viên ẩn — chỉ bạn còn thấy tài liệu này.");
        return text.toString();
    }

    public static String shareLabel(DocumentDTO document) {
        if (!document.isGroupDocument()) return "Công khai";
        String name = document.getStudyGroupName();
        return "Nhóm " + (name == null || name.isBlank() ? "#" + document.getStudyGroupId() : name);
    }

    public static String previewNoteText(DocumentDTO document) {
        String mode = document.getPreviewMode();
        if (DocumentFormats.PREVIEW_IMAGE.equals(mode)) {
            return document.getSizeBytes() > DocumentFormats.MAX_IMAGE_PREVIEW_BYTES
                    ? "Ảnh lớn hơn " + DocumentFormats.formatSize(DocumentFormats.MAX_IMAGE_PREVIEW_BYTES)
                    + " — hãy tải về để xem." : "Xem trước: hình ảnh.";
        }
        if (DocumentFormats.PREVIEW_TEXT.equals(mode)) {
            return "Xem trước: văn bản (tối đa " + DocumentFormats.formatSize(DocumentFormats.MAX_TEXT_PREVIEW_BYTES)
                    + " đầu tiên).";
        }
        if (DocumentFormats.PREVIEW_OFFICE_TEXT.equals(mode)) {
            return "Xem trước: chỉ phần chữ, không giữ định dạng và hình ảnh.";
        }
        return "Định dạng " + (document.getExtension() == null ? "" : document.getExtension().toUpperCase())
                + " chưa hỗ trợ xem trước. Hãy tải về để mở.";
    }



    private JComponent createTransferBar() {
        transferBar.setOpaque(false);
        transferProgress.setStringPainted(true);
        transferProgress.setPreferredSize(new Dimension(220, 22));
        transferLabel.setForeground(MainTheme.TEXT);
        cancelTransferButton.addActionListener(event -> { if (actions != null) actions.cancelTransfer(); });
        transferBar.add(transferLabel, BorderLayout.CENTER);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        right.setOpaque(false);
        right.add(transferProgress);
        right.add(cancelTransferButton);
        transferBar.add(right, BorderLayout.EAST);
        transferBar.setVisible(false);
        return transferBar;
    }

    
    public void startTransfer(String text) {
        transferring = true;
        transferProgress.setIndeterminate(false);
        transferLabel.setText(text);
        transferProgress.setValue(0);
        transferProgress.setString("0%");
        cancelTransferButton.setEnabled(true);
        transferBar.setVisible(true);
        uploadButton.setEnabled(false);
        showDetail(selected);
        revalidate();
    }

    
    public void startBusy(String text) {
        startTransfer(text);
        transferProgress.setIndeterminate(true);
        transferProgress.setString("");
        cancelTransferButton.setEnabled(false);
    }

    public void setTransferProgress(int percent) {
        transferProgress.setValue(percent);
        transferProgress.setString(percent + "%");
    }

    public void finishTransfer(String text) {
        transferring = false;
        transferProgress.setIndeterminate(false);
        transferBar.setVisible(text != null);
        transferLabel.setText(text == null ? " " : text);
        cancelTransferButton.setEnabled(false);
        uploadButton.setEnabled(available && (!groupMode || studyGroupId > 0));
        showDetail(selected);
        revalidate();
    }

    public boolean isTransferring() {
        return transferring;
    }



    public void showError(String message) {
        JOptionPane.showMessageDialog(SwingUtilities.getWindowAncestor(this), message, "Tài liệu",
                JOptionPane.ERROR_MESSAGE);
    }

    public void showInfo(String message) {
        JOptionPane.showMessageDialog(SwingUtilities.getWindowAncestor(this), message, "Tài liệu",
                JOptionPane.INFORMATION_MESSAGE);
    }

    public boolean confirm(String message) {
        return JOptionPane.showConfirmDialog(SwingUtilities.getWindowAncestor(this), message, "Tài liệu",
                JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) == JOptionPane.YES_OPTION;
    }

    static String formatTime(long millis) {
        return millis <= 0 ? "" : new SimpleDateFormat("dd/MM/yyyy HH:mm").format(new Date(millis));
    }

    static String escape(String text) {
        if (text == null) return "";
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\n", "<br>");
    }

    private static String blank(String text) {
        return text == null || text.isBlank() ? null : text.trim();
    }

    private static JLabel muted(String text) {
        JLabel label = new JLabel(text, SwingConstants.CENTER);
        label.setForeground(MainTheme.MUTED);
        return label;
    }

    private static JPanel centered(JComponent component) {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setOpaque(false);
        panel.add(component);
        return panel;
    }

    
    private static final class DocumentRenderer extends JPanel implements ListCellRenderer<DocumentDTO> {
        private final JLabel badge = new JLabel("", SwingConstants.CENTER);
        private final JLabel title = new JLabel();
        private final JLabel line1 = new JLabel();
        private final JLabel line2 = new JLabel();

        DocumentRenderer() {
            super(new BorderLayout(10, 0));
            setBorder(new CompoundBorder(new MatteBorder(0, 0, 1, 0, MainTheme.BORDER), new EmptyBorder(8, 10, 8, 10)));
            badge.setPreferredSize(new Dimension(52, 40));
            badge.setOpaque(true);
            badge.setFont(MainTheme.font(Font.BOLD, 11));
            title.setFont(MainTheme.font(Font.BOLD, 14));
            line1.setFont(MainTheme.font(Font.PLAIN, 12));
            line2.setFont(MainTheme.font(Font.PLAIN, 12));
            JPanel text = new JPanel(new GridLayout(3, 1, 0, 1));
            text.setOpaque(false);
            text.add(title);
            text.add(line1);
            text.add(line2);
            add(badge, BorderLayout.WEST);
            add(text, BorderLayout.CENTER);
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends DocumentDTO> list, DocumentDTO document,
                                                      int index, boolean isSelected, boolean cellHasFocus) {
            String extension = document.getExtension() == null ? "?" : document.getExtension().toUpperCase();
            badge.setText(extension);
            badge.setBackground(isSelected ? MainTheme.TEAL : MainTheme.MINT);
            badge.setForeground(isSelected ? Color.WHITE : MainTheme.TEAL_DARK);
            title.setText(document.getTitle());
            title.setForeground(MainTheme.TEXT);
            String subject = document.getSubject() == null || document.getSubject().isBlank()
                    ? "" : document.getSubject() + " • ";
            line1.setText(subject + DocumentFormats.kindLabel(document.getFileKind()) + " • "
                    + DocumentFormats.formatSize(document.getSizeBytes()) + " • " + shareLabel(document)
                    + (document.isHidden() ? " • Bị ẩn" : ""));
            line1.setForeground(document.isHidden() ? MainTheme.DANGER : MainTheme.MUTED);
            line2.setText((document.getUploaderName() == null ? "" : document.getUploaderName()) + " • "
                    + formatTime(document.getCreatedAt()));
            line2.setForeground(MainTheme.MUTED);
            setBackground(isSelected ? MainTheme.MINT : Color.WHITE);
            setOpaque(true);
            return this;
        }
    }
}
