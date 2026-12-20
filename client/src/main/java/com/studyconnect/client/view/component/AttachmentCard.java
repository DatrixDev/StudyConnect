package com.studyconnect.client.view.component;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.Locale;

public class AttachmentCard extends MainTheme.RoundedPanel {
    private final JLabel detailsLabel = new JLabel();
    private final JProgressBar progressBar = new JProgressBar(0, 100);
    private final String defaultDetails;
    private boolean busy;

    public AttachmentCard(
            String fileName,
            String details,
            String type
    ) {
        super(14);

        String safeFileName = fileName == null
                ? "Tệp đính kèm"
                : fileName.trim();

        String displayType = resolveDisplayType(
                safeFileName,
                type
        );

        String displayDetails = normalizeDetails(
                details,
                displayType
        );

        this.defaultDetails = displayDetails;

        setLayout(new BorderLayout(12, 0));
        setFill(MainTheme.SURFACE_ALT);
        setBorder(new EmptyBorder(8, 10, 8, 12));

        setPreferredSize(new Dimension(390, 62));
        setMaximumSize(new Dimension(430, 62));
        setAlignmentX(Component.LEFT_ALIGNMENT);

        add(
                createFileIcon(displayType),
                BorderLayout.WEST
        );

        add(
                createFileInformation(
                        safeFileName,
                        displayDetails
                ),
                BorderLayout.CENTER
        );

        setCursor(
                Cursor.getPredefinedCursor(
                        Cursor.HAND_CURSOR
                )
        );

        setToolTipText(safeFileName);
    }

    private JComponent createFileIcon(String displayType) {
        JLabel fileIcon = new JLabel(
                displayType,
                SwingConstants.CENTER
        );

        fileIcon.setOpaque(true);
        fileIcon.setForeground(MainTheme.ON_PRIMARY);
        fileIcon.setBackground(
                getFileTypeColor(displayType)
        );

        fileIcon.setFont(
                MainTheme.font(Font.BOLD, 10)
        );

        
        fileIcon.setPreferredSize(
                new Dimension(50, 40)
        );

        fileIcon.setMinimumSize(
                new Dimension(50, 40)
        );

        return fileIcon;
    }

    private JComponent createFileInformation(
            String fileName,
            String details
    ) {
        JPanel textPanel = new JPanel();
        textPanel.setOpaque(false);

        textPanel.setLayout(
                new BoxLayout(
                        textPanel,
                        BoxLayout.Y_AXIS
                )
        );

        JLabel nameLabel = new JLabel(fileName);
        nameLabel.setFont(
                MainTheme.font(Font.BOLD, 13)
        );
        nameLabel.setForeground(MainTheme.NAVY);
        nameLabel.setToolTipText(fileName);
        nameLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        detailsLabel.setText(details);
        detailsLabel.setFont(
                MainTheme.font(Font.PLAIN, 11)
        );
        detailsLabel.setForeground(MainTheme.MUTED);
        detailsLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        progressBar.setAlignmentX(Component.LEFT_ALIGNMENT);
        progressBar.setPreferredSize(new Dimension(260, 5));
        progressBar.setMaximumSize(new Dimension(Integer.MAX_VALUE, 5));
        progressBar.setForeground(MainTheme.TEAL);
        progressBar.setBorderPainted(false);
        progressBar.setVisible(false);

        textPanel.add(nameLabel);
        textPanel.add(Box.createVerticalStrut(3));
        textPanel.add(detailsLabel);
        textPanel.add(Box.createVerticalStrut(3));
        textPanel.add(progressBar);

        return textPanel;
    }

    
    public void showProgress(int percent) {
        int value = Math.max(0, Math.min(100, percent));
        busy = true;
        detailsLabel.setForeground(MainTheme.MUTED);
        detailsLabel.setText("Đang tải xuống... " + value + "%");
        progressBar.setValue(value);
        progressBar.setVisible(true);
        revalidate();
        repaint();
    }

    
    public void showStatus(String message, boolean error) {
        busy = false;
        progressBar.setVisible(false);
        String text = message == null || message.isBlank() ? defaultDetails : message;
        detailsLabel.setForeground(error ? MainTheme.DANGER : MainTheme.SUCCESS);
        detailsLabel.setText(text);
        detailsLabel.setToolTipText(text);
        revalidate();
        repaint();
    }

    public boolean isBusy() {
        return busy;
    }

    private String resolveDisplayType(
            String fileName,
            String providedType
    ) {
        String name = fileName == null
                ? ""
                : fileName.toLowerCase(Locale.ROOT);

        String type = providedType == null
                ? ""
                : providedType
                .trim()
                .toLowerCase(Locale.ROOT);

        if (name.endsWith(".pdf")
                || type.equals("application/pdf")
                || type.equals("pdf")) {
            return "PDF";
        }

        if (name.endsWith(".docx")
                || type.contains("wordprocessingml")
                || type.equals("docx")) {
            return "DOCX";
        }

        if (name.endsWith(".doc")
                || type.equals("application/msword")
                || type.equals("doc")) {
            return "DOC";
        }

        if (name.endsWith(".xlsx")
                || type.contains("spreadsheetml")
                || type.equals("xlsx")) {
            return "XLSX";
        }

        if (name.endsWith(".xls")
                || type.equals("application/vnd.ms-excel")
                || type.equals("xls")) {
            return "XLS";
        }

        if (name.endsWith(".pptx")
                || type.contains("presentationml")
                || type.equals("pptx")) {
            return "PPTX";
        }

        if (name.endsWith(".ppt")
                || type.equals("application/vnd.ms-powerpoint")
                || type.equals("ppt")) {
            return "PPT";
        }

        if (name.endsWith(".zip")
                || type.equals("application/zip")) {
            return "ZIP";
        }

        if (name.endsWith(".rar")) {
            return "RAR";
        }

        if (name.endsWith(".txt")
                || type.equals("text/plain")) {
            return "TXT";
        }

        if (name.matches(
                ".*\\.(png|jpg|jpeg|gif|webp|bmp)$"
        ) || type.startsWith("image/")
                || type.equals("image")) {
            return "IMAGE";
        }

        return "FILE";
    }

    private String normalizeDetails(
            String details,
            String displayType
    ) {
        if (details == null || details.isBlank()) {
            return displayType;
        }

        String normalized = details.trim();

        
        int separatorIndex = normalized.lastIndexOf('•');

        if (separatorIndex >= 0) {
            return normalized.substring(
                    0,
                    separatorIndex + 1
            ) + " " + displayType;
        }

        if (normalized.equalsIgnoreCase("DOCUMENT")
                || normalized.equalsIgnoreCase("IMAGE")) {
            return displayType;
        }

        return normalized + "  •  " + displayType;
    }

    private Color getFileTypeColor(String type) {
        return switch (type) {
            case "PDF" ->
                    new Color(239, 68, 68); // token-exempt: màu nhận diện loại tệp (PDF/Word/Excel/...) cố định, đủ đậm cho chữ trắng ở cả hai chế độ

            case "DOC", "DOCX" ->
                    new Color(37, 121, 230); // token-exempt: màu nhận diện loại tệp (PDF/Word/Excel/...) cố định, đủ đậm cho chữ trắng ở cả hai chế độ

            case "XLS", "XLSX" ->
                    new Color(22, 163, 74); // token-exempt: màu nhận diện loại tệp (PDF/Word/Excel/...) cố định, đủ đậm cho chữ trắng ở cả hai chế độ

            case "PPT", "PPTX" ->
                    new Color(234, 88, 12); // token-exempt: màu nhận diện loại tệp (PDF/Word/Excel/...) cố định, đủ đậm cho chữ trắng ở cả hai chế độ

            case "ZIP", "RAR" ->
                    new Color(126, 87, 194); // token-exempt: màu nhận diện loại tệp (PDF/Word/Excel/...) cố định, đủ đậm cho chữ trắng ở cả hai chế độ

            case "IMAGE" ->
                    new Color(5, 150, 105); // token-exempt: màu nhận diện loại tệp (PDF/Word/Excel/...) cố định, đủ đậm cho chữ trắng ở cả hai chế độ

            default ->
                    new Color(71, 85, 105); // token-exempt: màu nhận diện loại tệp (PDF/Word/Excel/...) cố định, đủ đậm cho chữ trắng ở cả hai chế độ
        };
    }
}