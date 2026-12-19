package com.studyconnect.client.view.learning;

import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.common.dto.FlashcardDTO;
import com.studyconnect.common.dto.FlashcardDeckDTO;
import com.studyconnect.common.dto.LearningCommandDTO;
import com.studyconnect.common.ui.StateView;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Tab "Thẻ ghi nhớ": bộ thẻ, quản lý thẻ và phiên ôn tập. */
public class FlashcardPanel extends JPanel {
    private static final long DAY = 24L * 60 * 60 * 1000;

    private final LearningPage page;
    private final CardLayout screens = new CardLayout();
    private final FlashcardStudy study;

    private final DefaultListModel<FlashcardDeckDTO> model = new DefaultListModel<>();
    private final JList<FlashcardDeckDTO> list = new JList<>(model) {
        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }
    };
    private final CardLayout listCards = new CardLayout();
    private final JPanel listHost = new JPanel(listCards);
    private final StateView listState = new StateView();
    private final JButton createButton = MainTheme.textButton("Tạo bộ thẻ", true);
    private final JMenuItem generateItem = new JMenuItem("Tạo bằng Nexora AI...");

    private final CardLayout detailCards = new CardLayout();
    private final JPanel detailHost = new JPanel(detailCards);
    private final LearningUi.Message detailMessage = new LearningUi.Message();
    private final JLabel title = LearningUi.title(" ", 17);
    private final JLabel meta = LearningUi.muted(" ");
    private final JLabel state = new JLabel(" ");
    private final LearningUi.Tile totalTile = new LearningUi.Tile("Tổng số thẻ");
    private final LearningUi.Tile dueTile = new LearningUi.Tile("Đến hạn ôn");
    private final LearningUi.Tile newTile = new LearningUi.Tile("Thẻ mới");
    private final LearningUi.Tile masteredTile = new LearningUi.Tile("Đã thuộc (≥ 21 ngày)");
    private final JButton dueButton = MainTheme.textButton("Ôn thẻ đến hạn", true);
    private final JButton allButton = MainTheme.textButton("Học tất cả", false);
    private final JButton forgotButton = MainTheme.textButton("Ôn thẻ chưa nhớ", false);
    private final JButton addButton = MainTheme.textButton("Thêm thẻ", false);
    private final JButton renameButton = MainTheme.textButton("Đổi tên", false);
    private final JButton cancelButton = MainTheme.textButton("Hủy tạo", false);
    private final JButton deleteButton = MainTheme.textButton("Xóa", false);
    private final DefaultListModel<FlashcardDTO> cardModel = new DefaultListModel<>();
    private final JList<FlashcardDTO> cardList = new JList<>(cardModel) {
        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }
    };
    private final JButton editCardButton = MainTheme.textButton("Sửa thẻ", false);
    private final JButton deleteCardButton = MainTheme.textButton("Xóa thẻ", false);
    private FlashcardDeckDTO current;
    private boolean suppressSelection;

    FlashcardPanel(LearningPage page) {
        this.page = page;
        this.study = new FlashcardStudy(page, this::showDecks);
        setLayout(screens);
        setOpaque(false);
        JPanel decks = new JPanel(new BorderLayout(14, 0));
        decks.setOpaque(false);
        decks.add(listCard(), BorderLayout.WEST);
        decks.add(detailCard(), BorderLayout.CENTER);
        add(decks, "decks");
        add(study, "study");
        listState.showEmpty("Chưa tải bộ thẻ.", null);
        showListState();
        showDetailMessage("Chọn một bộ thẻ để ôn tập, hoặc bấm \"Tạo bộ thẻ\".");
    }

    private JComponent listCard() {
        MainTheme.RoundedPanel card = LearningUi.card(new BorderLayout(0, 10));
        card.setPreferredSize(new Dimension(330, 0));
        JPanel header = new JPanel(new BorderLayout(8, 0));
        header.setOpaque(false);
        header.add(LearningUi.title("Bộ thẻ ghi nhớ", 15), BorderLayout.CENTER);
        JPopupMenu menu = new JPopupMenu();
        generateItem.addActionListener(event -> page.openGenerator(LearningCommandDTO.KIND_FLASHCARD, null));
        JMenuItem manual = new JMenuItem("Tự tạo bộ thẻ...");
        manual.addActionListener(event -> createManualDeck());
        menu.add(generateItem);
        menu.add(manual);
        createButton.addActionListener(event -> menu.show(createButton, 0, createButton.getHeight()));
        header.add(createButton, BorderLayout.EAST);
        card.add(header, BorderLayout.NORTH);
        list.setCellRenderer(new DeckRenderer());
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.getAccessibleContext().setAccessibleName("Danh sách bộ thẻ");
        list.addListSelectionListener(event -> {
            if (event.getValueIsAdjusting() || suppressSelection) return;
            FlashcardDeckDTO selected = list.getSelectedValue();
            if (selected != null && page.actions() != null) {
                current = selected;
                render(selected);
                page.actions().openDeck(selected.getId());
            }
        });
        listHost.setOpaque(false);
        listHost.add(MainTheme.scrollPane(list), "list");
        listState.setTextWidth(240);
        listHost.add(listState, "state");
        card.add(listHost, BorderLayout.CENTER);
        return card;
    }

    private JComponent detailCard() {
        MainTheme.RoundedPanel card = LearningUi.card(new BorderLayout());
        JPanel view = new JPanel(new BorderLayout(0, 10));
        view.setOpaque(false);
        JPanel top = new JPanel();
        top.setOpaque(false);
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        state.setFont(MainTheme.font(Font.BOLD, 12));
        for (JComponent component : new JComponent[]{title, meta, state}) {
            component.setAlignmentX(LEFT_ALIGNMENT);
            top.add(component);
            top.add(Box.createVerticalStrut(4));
        }
        JPanel tiles = new JPanel(new GridLayout(1, 4, 10, 0));
        tiles.setOpaque(false);
        tiles.setAlignmentX(LEFT_ALIGNMENT);
        for (LearningUi.Tile tile : new LearningUi.Tile[]{totalTile, dueTile, newTile, masteredTile}) tiles.add(tile);
        tiles.setMaximumSize(new Dimension(Integer.MAX_VALUE, 80));
        top.add(Box.createVerticalStrut(6));
        top.add(tiles);
        top.add(Box.createVerticalStrut(8));
        JPanel buttons = LearningUi.row(FlowLayout.LEFT, 6);
        buttons.setAlignmentX(LEFT_ALIGNMENT);
        dueButton.addActionListener(event -> startStudy(FlashcardStudy.MODE_DUE));
        allButton.addActionListener(event -> startStudy(FlashcardStudy.MODE_ALL));
        forgotButton.addActionListener(event -> startStudy(FlashcardStudy.MODE_FORGOT));
        addButton.addActionListener(event -> editCard(null));
        renameButton.addActionListener(event -> {
            if (current == null || page.actions() == null) return;
            String value = LearningUi.askTitle(this, "Tên bộ thẻ:", current.getTitle(), LearningCommandDTO.MAX_TITLE_LENGTH);
            if (value != null) page.actions().renameDeck(current.getId(), value);
        });
        cancelButton.addActionListener(event -> {
            if (current != null && page.actions() != null) {
                page.actions().cancel(LearningCommandDTO.KIND_FLASHCARD, current.getId());
            }
        });
        deleteButton.setForeground(MainTheme.DANGER);
        deleteButton.addActionListener(event -> {
            if (current == null || page.actions() == null) return;
            if (LearningUi.confirm(this, "Xóa bộ thẻ \"" + current.getTitle() + "\" cùng toàn bộ thẻ và tiến độ ôn tập?",
                    "Xóa bộ thẻ")) {
                page.actions().deleteDeck(current.getId());
            }
        });
        for (JButton button : new JButton[]{dueButton, allButton, forgotButton, addButton, renameButton, cancelButton,
                deleteButton}) {
            buttons.add(button);
        }
        top.add(buttons);
        view.add(top, BorderLayout.NORTH);

        JPanel cardsPanel = new JPanel(new BorderLayout(0, 6));
        cardsPanel.setOpaque(false);
        JPanel cardsHeader = new JPanel(new BorderLayout());
        cardsHeader.setOpaque(false);
        cardsHeader.add(LearningUi.title("Các thẻ", 14), BorderLayout.WEST);
        JPanel cardButtons = LearningUi.row(FlowLayout.RIGHT, 6);
        editCardButton.addActionListener(event -> editCard(cardList.getSelectedValue()));
        deleteCardButton.setForeground(MainTheme.DANGER);
        deleteCardButton.addActionListener(event -> deleteCard(cardList.getSelectedValue()));
        cardButtons.add(editCardButton);
        cardButtons.add(deleteCardButton);
        cardsHeader.add(cardButtons, BorderLayout.EAST);
        cardsPanel.add(cardsHeader, BorderLayout.NORTH);
        cardList.setCellRenderer(new CardRenderer());
        cardList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        cardList.getAccessibleContext().setAccessibleName("Các thẻ trong bộ");
        cardList.addListSelectionListener(event -> updateCardButtons());
        cardList.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent event) {
                if (event.getClickCount() == 2 && cardList.getSelectedValue() != null) editCard(cardList.getSelectedValue());
            }
        });
        cardsPanel.add(MainTheme.scrollPane(cardList), BorderLayout.CENTER);
        view.add(cardsPanel, BorderLayout.CENTER);

        detailHost.setOpaque(false);
        detailHost.add(view, "view");
        detailHost.add(detailMessage, "message");
        card.add(detailHost, BorderLayout.CENTER);
        return card;
    }

    void setGeneratorAvailable(boolean available) {
        generateItem.setEnabled(available);
        generateItem.setToolTipText(available ? null : "Server chưa cấu hình workflow tạo thẻ (NEXORA_FLASHCARD_URL)");
    }

    public void showLoading() {
        if (model.isEmpty()) {
            listState.showLoading("Đang tải bộ thẻ...");
            showListState();
        }
    }

    public void showError(String text) {
        if (model.isEmpty()) {
            listState.showError(text, page.actions() == null ? null : this::reload);
            showListState();
        } else {
            page.showNotice(text, true);
        }
    }

    /** "Thử lại": tải lại danh sách như khi mở tab Thẻ ghi nhớ. */
    private void reload() {
        if (page.actions() != null) page.actions().tabShown(LearningPage.TAB_FLASHCARD);
    }

    public void setDecks(List<FlashcardDeckDTO> decks) {
        suppressSelection = true;
        try {
            model.clear();
            if (decks != null) for (FlashcardDeckDTO deck : decks) model.addElement(deck);
            if (current != null) {
                for (int i = 0; i < model.size(); i++) if (model.get(i).getId() == current.getId()) list.setSelectedIndex(i);
            }
        } finally {
            suppressSelection = false;
        }
        if (model.isEmpty()) {
            showEmptyList();
        } else {
            listCards.show(listHost, "list");
        }
    }

    private void showEmptyList() {
        listState.showEmpty("Chưa có bộ thẻ nào.",
                "Tạo bằng Nexora từ tài liệu, chủ đề, cuộc trò chuyện, hoặc tự tạo thẻ.");
        showListState();
    }

    /** Bộ thẻ đầy đủ (có danh sách thẻ và tiến độ ôn của người dùng). */
    public void showDeck(FlashcardDeckDTO deck) {
        if (deck == null) return;
        boolean same = current != null && current.getId() == deck.getId();
        current = deck;
        suppressSelection = true;
        try {
            for (int i = 0; i < model.size(); i++) {
                if (model.get(i).getId() == deck.getId()) {
                    model.set(i, deck);
                    list.setSelectedIndex(i);
                }
            }
        } finally {
            suppressSelection = false;
        }
        render(deck);
        Long selected = same && cardList.getSelectedValue() != null ? cardList.getSelectedValue().getId() : null;
        cardModel.clear();
        if (deck.getCards() != null) for (FlashcardDTO card : deck.getCards()) cardModel.addElement(card);
        if (selected != null) {
            for (int i = 0; i < cardModel.size(); i++) if (cardModel.get(i).getId() == selected) cardList.setSelectedIndex(i);
        }
        updateCardButtons();
    }

    private void render(FlashcardDeckDTO deck) {
        title.setText(LearningUi.wrap(deck.getTitle(), 560));
        String source = LearningUi.sourceText(deck.getSource(), deck.getTopic());
        meta.setText(LearningUi.wrap(LearningUi.meta(LearningCommandDTO.cardKindLabel(deck.getKind()),
                source.isEmpty() ? "Tự tạo" : source, LearningCommandDTO.languageLabel(deck.getLanguage()),
                LearningUi.dateTime(deck.getCreatedAt())), 560));
        boolean ready = LearningUi.READY.equals(deck.getStatus());
        boolean pending = LearningUi.PENDING.equals(deck.getStatus());
        String stateText = ready ? (deck.getDueCount() > 0 ? "Có " + deck.getDueCount() + " thẻ cần ôn hôm nay."
                : deck.getCardCount() == 0 ? "Bộ thẻ chưa có thẻ nào." : "Không có thẻ đến hạn. Bạn đã ôn xong hôm nay!")
                : pending ? "Nexora đang tạo thẻ... Bộ thẻ sẽ tự cập nhật khi xong."
                : deck.getErrorMessage() == null ? LearningUi.statusText(deck.getStatus(), null) : deck.getErrorMessage();
        state.setText(LearningUi.wrap(stateText, 560));
        state.setForeground(ready ? MainTheme.TEAL_DARK : LearningUi.statusColor(deck.getStatus()));
        totalTile.set(String.valueOf(deck.getCardCount()));
        dueTile.set(String.valueOf(deck.getDueCount()));
        newTile.set(String.valueOf(deck.getNewCount()));
        masteredTile.set(String.valueOf(deck.getMasteredCount()));
        boolean hasCards = ready && deck.getCardCount() > 0;
        dueButton.setText("Ôn thẻ đến hạn (" + deck.getDueCount() + ")");
        dueButton.setEnabled(hasCards && deck.getDueCount() > 0);
        allButton.setEnabled(hasCards);
        forgotButton.setEnabled(hasCards);
        addButton.setVisible(ready);
        renameButton.setVisible(!pending);
        cancelButton.setVisible(pending);
        detailCards.show(detailHost, "view");
    }

    private void updateCardButtons() {
        boolean selected = cardList.getSelectedValue() != null && current != null
                && LearningUi.READY.equals(current.getStatus());
        editCardButton.setEnabled(selected);
        deleteCardButton.setEnabled(selected);
    }

    private void startStudy(String mode) {
        if (current == null || current.getCards() == null) return;
        List<FlashcardDTO> selection = FlashcardStudy.select(current, mode, System.currentTimeMillis());
        if (!study.begin(current, selection)) {
            page.showNotice(FlashcardStudy.MODE_FORGOT.equals(mode) ? "Không có thẻ nào bị quên ở lần ôn trước."
                    : "Không có thẻ đến hạn.", false);
            return;
        }
        screens.show(this, "study");
    }

    /** Server đã ghi kết quả ôn một thẻ. */
    public void cardReviewed(FlashcardDTO card) {
        study.reviewed(card);
    }

    public void reviewFailed(String message) {
        study.reviewFailed();
        page.showNotice(message, true);
    }

    public void showDecks() {
        screens.show(this, "decks");
        if (current != null && page.actions() != null) page.actions().openDeck(current.getId());
    }

    public void deckRemoved(long id) {
        for (int i = 0; i < model.size(); i++) {
            if (model.get(i).getId() == id) {
                model.remove(i);
                break;
            }
        }
        if (current != null && current.getId() == id) {
            current = null;
            cardModel.clear();
            showDetailMessage("Đã xóa bộ thẻ.");
            screens.show(this, "decks");
        }
        if (model.isEmpty()) showEmptyList();
    }

    public void cardRemoved(long cardId) {
        for (int i = 0; i < cardModel.size(); i++) {
            if (cardModel.get(i).getId() == cardId) {
                cardModel.remove(i);
                break;
            }
        }
        updateCardButtons();
    }

    public Long currentId() {
        return current == null ? null : current.getId();
    }

    public boolean studying() {
        return study.active();
    }

    private void createManualDeck() {
        if (page.actions() == null) return;
        JTextField name = new JTextField();
        JComboBox<LearningGenerateDialog.Option> kind = new JComboBox<>();
        for (String value : new String[]{LearningCommandDTO.CARDS_TOPIC, LearningCommandDTO.CARDS_VOCABULARY,
                LearningCommandDTO.CARDS_FORMULA, LearningCommandDTO.CARDS_PROGRAMMING}) {
            kind.addItem(new LearningGenerateDialog.Option(value, LearningCommandDTO.cardKindLabel(value)));
        }
        JTextField topic = new JTextField();
        JComboBox<LearningGenerateDialog.Option> language = new JComboBox<>();
        for (String value : LearningCommandDTO.languages()) {
            language.addItem(new LearningGenerateDialog.Option(value, LearningCommandDTO.languageLabel(value)));
        }
        JPanel form = new JPanel(new GridLayout(0, 1, 0, 4));
        form.add(new JLabel("Tên bộ thẻ"));
        form.add(name);
        form.add(new JLabel("Loại thẻ"));
        form.add(kind);
        form.add(new JLabel("Chủ đề (không bắt buộc)"));
        form.add(topic);
        form.add(new JLabel("Ngôn ngữ"));
        form.add(language);
        while (true) {
            int choice = JOptionPane.showConfirmDialog(this, form, "Tự tạo bộ thẻ", JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.PLAIN_MESSAGE);
            if (choice != JOptionPane.OK_OPTION) return;
            String error = deckError(name.getText(), topic.getText());
            if (error == null) break;
            JOptionPane.showMessageDialog(this, error, "Tự tạo bộ thẻ", JOptionPane.WARNING_MESSAGE);
        }
        LearningCommandDTO command = new LearningCommandDTO();
        command.setTitle(name.getText().trim());
        command.setCardKind(((LearningGenerateDialog.Option) Objects.requireNonNull(kind.getSelectedItem())).value());
        if (!topic.getText().isBlank()) command.setTopic(topic.getText().trim());
        command.setLanguage(((LearningGenerateDialog.Option) Objects.requireNonNull(language.getSelectedItem())).value());
        page.actions().createDeck(command);
    }

    static String deckError(String name, String topic) {
        String title = name == null ? "" : name.trim();
        if (title.isEmpty()) return "Hãy nhập tên bộ thẻ.";
        if (title.length() > LearningCommandDTO.MAX_TITLE_LENGTH) {
            return "Tên tối đa " + LearningCommandDTO.MAX_TITLE_LENGTH + " ký tự.";
        }
        if (topic != null && topic.trim().length() > LearningCommandDTO.MAX_TOPIC_LENGTH) {
            return "Chủ đề tối đa " + LearningCommandDTO.MAX_TOPIC_LENGTH + " ký tự.";
        }
        return null;
    }

    private void editCard(FlashcardDTO card) {
        if (current == null || page.actions() == null || !LearningUi.READY.equals(current.getStatus())) return;
        JTextArea front = new JTextArea(card == null ? "" : card.getFront(), 3, 40);
        JTextArea back = new JTextArea(card == null ? "" : card.getBack(), 6, 40);
        for (JTextArea area : new JTextArea[]{front, back}) {
            area.setLineWrap(true);
            area.setWrapStyleWord(true);
            area.setFont(MainTheme.font(Font.PLAIN, 13));
        }
        JTextField topic = new JTextField(card == null || card.getTopic() == null ? "" : card.getTopic());
        JComboBox<LearningGenerateDialog.Option> difficulty = new JComboBox<>();
        difficulty.addItem(new LearningGenerateDialog.Option(null, "Không đặt"));
        for (String value : new String[]{LearningCommandDTO.DIFFICULTY_EASY, LearningCommandDTO.DIFFICULTY_MEDIUM,
                LearningCommandDTO.DIFFICULTY_HARD}) {
            difficulty.addItem(new LearningGenerateDialog.Option(value, LearningCommandDTO.difficultyLabel(value)));
            if (card != null && value.equals(card.getDifficulty())) difficulty.setSelectedIndex(difficulty.getItemCount() - 1);
        }
        JPanel form = new JPanel(new BorderLayout(0, 6));
        JPanel fields = new JPanel();
        fields.setLayout(new BoxLayout(fields, BoxLayout.Y_AXIS));
        fields.add(new JLabel("Mặt trước (câu hỏi, từ, khái niệm)"));
        fields.add(new JScrollPane(front));
        fields.add(new JLabel("Mặt sau (câu trả lời, nghĩa, giải thích)"));
        fields.add(new JScrollPane(back));
        fields.add(new JLabel("Chủ đề (không bắt buộc)"));
        fields.add(topic);
        fields.add(new JLabel("Độ khó"));
        fields.add(difficulty);
        for (Component component : fields.getComponents()) ((JComponent) component).setAlignmentX(LEFT_ALIGNMENT);
        form.add(fields, BorderLayout.CENTER);
        while (true) {
            int choice = JOptionPane.showConfirmDialog(this, form, card == null ? "Thêm thẻ" : "Sửa thẻ",
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
            if (choice != JOptionPane.OK_OPTION) return;
            String error = cardError(front.getText(), back.getText(), topic.getText());
            if (error == null) break;
            JOptionPane.showMessageDialog(this, error, "Thẻ ghi nhớ", JOptionPane.WARNING_MESSAGE);
        }
        LearningCommandDTO command = new LearningCommandDTO();
        if (card == null) command.setId(current.getId());
        else command.setCardId(card.getId());
        command.setFront(front.getText().trim());
        command.setBack(back.getText().trim());
        command.setTopic(topic.getText().isBlank() ? null : topic.getText().trim());
        command.setDifficulty(((LearningGenerateDialog.Option) Objects.requireNonNull(difficulty.getSelectedItem())).value());
        page.actions().saveCard(command);
    }

    static String cardError(String front, String back, String topic) {
        String f = front == null ? "" : front.trim();
        String b = back == null ? "" : back.trim();
        if (f.isEmpty() || b.isEmpty()) return "Hãy nhập cả mặt trước và mặt sau.";
        if (f.length() > LearningCommandDTO.MAX_FRONT_LENGTH) {
            return "Mặt trước tối đa " + LearningCommandDTO.MAX_FRONT_LENGTH + " ký tự.";
        }
        if (b.length() > LearningCommandDTO.MAX_BACK_LENGTH) {
            return "Mặt sau tối đa " + LearningCommandDTO.MAX_BACK_LENGTH + " ký tự.";
        }
        if (topic != null && topic.trim().length() > LearningCommandDTO.MAX_TOPIC_LENGTH) {
            return "Chủ đề tối đa " + LearningCommandDTO.MAX_TOPIC_LENGTH + " ký tự.";
        }
        return null;
    }

    private void deleteCard(FlashcardDTO card) {
        if (card == null || current == null || page.actions() == null) return;
        if (LearningUi.confirm(this, "Xóa thẻ \"" + abbreviate(card.getFront(), 60) + "\"?", "Xóa thẻ")) {
            page.actions().deleteCard(current.getId(), card.getId());
        }
    }

    private static String abbreviate(String text, int max) {
        if (text == null) return "";
        String single = text.replace('\n', ' ');
        return single.length() <= max ? single : single.substring(0, max - 1) + "…";
    }

    /** Lịch ôn của một thẻ cho người đọc: "Thẻ mới", "Đến hạn", "Ôn lại sau 3 ngày"... */
    static String schedule(FlashcardDTO card, long now) {
        if (card.getReviewCount() == 0 || card.getDueAt() == null) return "Thẻ mới";
        long wait = card.getDueAt() - now;
        if (wait <= 0) return "Đến hạn ôn";
        if (wait < DAY) return "Ôn lại hôm nay";
        long days = (wait + DAY - 1) / DAY;
        return "Ôn lại sau " + days + " ngày";
    }

    private void showListState() {
        listCards.show(listHost, "state");
    }

    private void showDetailMessage(String text) {
        detailMessage.show(text, false);
        detailCards.show(detailHost, "message");
    }

    // Kiểm thử
    FlashcardStudy study() {
        return study;
    }

    List<String> rows() {
        List<String> rows = new ArrayList<>();
        for (int i = 0; i < model.size(); i++) {
            FlashcardDeckDTO deck = model.get(i);
            rows.add(deck.getTitle() + " — " + deck.getCardCount() + " thẻ — đến hạn " + deck.getDueCount());
        }
        return rows;
    }

    List<String> cardRows() {
        List<String> rows = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (int i = 0; i < cardModel.size(); i++) rows.add(cardModel.get(i).getFront() + " — " + schedule(cardModel.get(i), now));
        return rows;
    }

    String stateText() {
        return state.getText().replaceAll("<[^>]+>", "");
    }

    void study(String mode) {
        startStudy(mode);
    }

    private static final class DeckRenderer extends JPanel implements ListCellRenderer<FlashcardDeckDTO> {
        private final JLabel name = new JLabel();
        private final JLabel sub = new JLabel();
        private final JLabel badge = new JLabel();

        DeckRenderer() {
            super(new BorderLayout(8, 2));
            setBorder(new EmptyBorder(8, 8, 8, 8));
            name.setFont(MainTheme.font(Font.BOLD, 13));
            name.setForeground(MainTheme.TEXT);
            sub.setFont(MainTheme.font(Font.PLAIN, 12));
            sub.setForeground(MainTheme.MUTED);
            badge.setFont(MainTheme.font(Font.BOLD, 11));
            JPanel text = new JPanel(new GridLayout(2, 1, 0, 2));
            text.setOpaque(false);
            text.add(name);
            text.add(sub);
            add(text, BorderLayout.CENTER);
            add(badge, BorderLayout.EAST);
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends FlashcardDeckDTO> source, FlashcardDeckDTO deck,
                                                      int index, boolean selected, boolean focused) {
            name.setText(deck.getTitle());
            sub.setText(deck.getCardCount() + " thẻ • " + LearningCommandDTO.cardKindLabel(deck.getKind()));
            if (LearningUi.READY.equals(deck.getStatus())) {
                badge.setText(deck.getDueCount() > 0 ? deck.getDueCount() + " cần ôn" : "Đã ôn");
                badge.setForeground(deck.getDueCount() > 0 ? LearningUi.WARNING : MainTheme.TEAL_DARK);
            } else {
                badge.setText(LearningUi.statusText(deck.getStatus(), deck.getJobStatus()));
                badge.setForeground(LearningUi.statusColor(deck.getStatus()));
            }
            setBackground(selected ? MainTheme.MINT : MainTheme.SURFACE);
            setOpaque(true);
            getAccessibleContext().setAccessibleName(deck.getTitle() + ", " + sub.getText() + ", " + badge.getText());
            return this;
        }
    }

    private static final class CardRenderer extends JPanel implements ListCellRenderer<FlashcardDTO> {
        private final JLabel front = new JLabel();
        private final JLabel back = new JLabel();
        private final JLabel due = new JLabel();

        CardRenderer() {
            super(new BorderLayout(8, 2));
            setBorder(new EmptyBorder(7, 8, 7, 8));
            front.setFont(MainTheme.font(Font.BOLD, 13));
            front.setForeground(MainTheme.TEXT);
            back.setFont(MainTheme.font(Font.PLAIN, 12));
            back.setForeground(MainTheme.MUTED);
            due.setFont(MainTheme.font(Font.PLAIN, 11));
            JPanel text = new JPanel(new GridLayout(2, 1, 0, 2));
            text.setOpaque(false);
            text.add(front);
            text.add(back);
            add(text, BorderLayout.CENTER);
            add(due, BorderLayout.EAST);
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends FlashcardDTO> source, FlashcardDTO card, int index,
                                                      boolean selected, boolean focused) {
            front.setText(abbreviate(card.getFront(), 90));
            back.setText(abbreviate(card.getBack(), 110));
            String schedule = schedule(card, System.currentTimeMillis());
            due.setText(schedule);
            due.setForeground(schedule.startsWith("Đến hạn") ? LearningUi.WARNING : MainTheme.MUTED);
            setBackground(selected ? MainTheme.MINT : MainTheme.SURFACE);
            setOpaque(true);
            getAccessibleContext().setAccessibleName(card.getFront() + ", " + schedule);
            return this;
        }
    }
}
