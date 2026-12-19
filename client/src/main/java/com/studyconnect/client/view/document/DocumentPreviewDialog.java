package com.studyconnect.client.view.document;

import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.common.dto.DocumentDTO;
import com.studyconnect.common.util.DocumentFormats;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;


public final class DocumentPreviewDialog extends JDialog {
    private static final int MAX_WIDTH = 960;
    private static final int MAX_HEIGHT = 680;

    private DocumentPreviewDialog(Window owner, DocumentDTO document, JComponent body, String note) {
        super(owner, "Xem trước: " + document.getTitle(), ModalityType.MODELESS);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        JPanel content = new JPanel(new BorderLayout(0, 8));
        content.setBorder(new EmptyBorder(12, 12, 12, 12));
        content.setBackground(Color.WHITE);
        JLabel header = new JLabel("<html><b>" + DocumentLibraryPanel.escape(document.getOriginalName()) + "</b> — "
                + DocumentLibraryPanel.escape(DocumentFormats.kindLabel(document.getFileKind())) + ", "
                + DocumentFormats.formatSize(document.getSizeBytes()) + "</html>");
        content.add(header, BorderLayout.NORTH);
        content.add(body, BorderLayout.CENTER);
        JPanel bottom = new JPanel(new BorderLayout(8, 0));
        bottom.setOpaque(false);
        JLabel noteLabel = new JLabel(note == null ? " " : "<html>" + DocumentLibraryPanel.escape(note) + "</html>");
        noteLabel.setForeground(MainTheme.MUTED);
        bottom.add(noteLabel, BorderLayout.CENTER);
        JButton close = MainTheme.textButton("Đóng", false);
        close.addActionListener(event -> dispose());
        bottom.add(close, BorderLayout.EAST);
        content.add(bottom, BorderLayout.SOUTH);
        setContentPane(content);
        getRootPane().registerKeyboardAction(event -> dispose(), KeyStroke.getKeyStroke("ESCAPE"),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        pack();
        setSize(Math.min(getWidth(), MAX_WIDTH + 40), Math.min(getHeight(), MAX_HEIGHT + 120));
        setLocationRelativeTo(owner);
    }

    
    public static void open(Window owner, DocumentDTO document, String mode, byte[] data) {
        JComponent body;
        String note;
        if (DocumentFormats.PREVIEW_IMAGE.equals(mode)) {
            BufferedImage image;
            try {
                image = ImageIO.read(new ByteArrayInputStream(data));
            } catch (IOException exception) {
                image = null;
            }
            if (image == null) throw new IllegalArgumentException("Không đọc được ảnh. Hãy tải về để mở.");
            Image scaled = scale(image);
            JLabel picture = new JLabel(new ImageIcon(scaled));
            picture.getAccessibleContext().setAccessibleName("Ảnh xem trước " + document.getTitle());
            body = new JScrollPane(picture);
            note = scaled == image ? null : "Ảnh đã thu nhỏ để vừa cửa sổ (gốc " + image.getWidth() + "×"
                    + image.getHeight() + "). Tải về để xem kích thước đầy đủ.";
        } else if (DocumentFormats.PREVIEW_TEXT.equals(mode) || DocumentFormats.PREVIEW_OFFICE_TEXT.equals(mode)) {
            String text = new String(data, StandardCharsets.UTF_8);
            JTextArea area = new JTextArea(text.isEmpty() ? "(Tài liệu không có chữ để hiển thị)" : text);
            area.setEditable(false);
            area.setLineWrap(true);
            area.setWrapStyleWord(true);
            area.setFont(DocumentFormats.KIND_SHEET.equals(document.getFileKind())
                    ? new Font(Font.MONOSPACED, Font.PLAIN, 13) : MainTheme.font(Font.PLAIN, 14));
            area.setCaretPosition(0);
            area.setBorder(new EmptyBorder(8, 8, 8, 8));
            JScrollPane scroll = new JScrollPane(area);
            scroll.setPreferredSize(new Dimension(780, 560));
            body = scroll;
            note = textNote(document, mode, data.length);
        } else {
            throw new IllegalArgumentException("Định dạng này chưa hỗ trợ xem trước. Hãy tải về để mở.");
        }
        new DocumentPreviewDialog(owner, document, body, note).setVisible(true);
    }

    static String textNote(DocumentDTO document, String mode, int receivedBytes) {
        if (DocumentFormats.PREVIEW_OFFICE_TEXT.equals(mode)) {
            return "Chỉ hiển thị phần chữ trích từ tệp, không giữ định dạng, bảng và hình ảnh. Tải về để xem bản gốc.";
        }
        if (document.getSizeBytes() > receivedBytes) {
            return "Chỉ hiển thị " + DocumentFormats.formatSize(receivedBytes) + " đầu tiên của "
                    + DocumentFormats.formatSize(document.getSizeBytes()) + ". Tải về để xem đầy đủ.";
        }
        return null;
    }

    private static Image scale(BufferedImage image) {
        double ratio = Math.min(1.0, Math.min((double) MAX_WIDTH / image.getWidth(), (double) MAX_HEIGHT / image.getHeight()));
        if (ratio >= 1.0) return image;
        return image.getScaledInstance(Math.max(1, (int) (image.getWidth() * ratio)),
                Math.max(1, (int) (image.getHeight() * ratio)), Image.SCALE_SMOOTH);
    }
}
