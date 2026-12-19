package com.studyconnect.client.view.component;

import com.studyconnect.client.model.CurrentUser;
import com.studyconnect.client.network.file.FileTransferClient;
import com.studyconnect.common.dto.PostAttachmentDTO;
import com.studyconnect.common.dto.PostDTO;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import java.util.function.LongConsumer;

public class PostCard extends MainTheme.RoundedPanel {
    private static final int MAX_IMAGE_WIDTH = 620;
    private static final int MAX_IMAGE_HEIGHT = 420;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final FileTransferClient fileTransferClient;
    private PostDTO post;

    private final AvatarView avatar;
    private final JLabel authorLabel = new JLabel();
    private final JLabel timeLabel = new JLabel();
    private final JLabel tagLabel = new JLabel();
    private final JLabel titleLabel = new JLabel();
    private final JLabel bodyLabel = new JLabel();
    private final JButton likeButton;
    private final JButton commentButton;
    private final JButton moreButton;

    private Consumer<PostAttachmentDTO> askAiListener;
    private Consumer<PostDTO> editListener;
    private Consumer<PostDTO> deleteListener;
    private LongConsumer authorListener;

    private int likeCount;
    private boolean liked;
    private int commentCount;

    public PostCard(PostDTO post, FileTransferClient fileTransferClient) {
        super(18);
        if (post == null) {
            throw new IllegalArgumentException("PostDTO không được null");
        }

        this.post = post;
        this.fileTransferClient = fileTransferClient;
        this.likeCount = Math.max(0, post.getLikeCount());
        this.liked = post.isLikedByCurrentUser();
        this.commentCount = Math.max(0, post.getCommentCount());

        avatar = new AvatarView(authorName(post), 46);
        likeButton = action(MainTheme.IconType.LIKE, "");
        updateLikeButton();
        commentButton = action(
                MainTheme.IconType.COMMENT,
                "Bình luận (" + commentCount + ")"
        );
        moreButton = action(MainTheme.IconType.MORE, "");
        moreButton.setToolTipText("Tùy chọn bài viết");
        moreButton.addActionListener(event -> showPostMenu());

        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        setBorder(new EmptyBorder(16, 18, 16, 22));
        setAlignmentX(Component.LEFT_ALIGNMENT);
        setMaximumSize(
                new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE)
        );

        add(createHeader());
        add(Box.createVerticalStrut(10));

        titleLabel.setFont(MainTheme.font(Font.BOLD, 16));
        titleLabel.setForeground(MainTheme.TEXT);
        titleLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        add(titleLabel);
        add(Box.createVerticalStrut(5));

        bodyLabel.setFont(MainTheme.font(Font.PLAIN, 13));
        bodyLabel.setForeground(MainTheme.TEXT);
        bodyLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        add(bodyLabel);
        add(Box.createVerticalStrut(10));

        addAttachments(post.getAttachments());
        add(createActions());

        showPostContent();
        refreshPermissions();
    }

    private void showPostContent() {
        authorLabel.setText(authorName(post));
        avatar.setAvatar(post.getAuthorId(), post.getAuthorAvatarUrl());

        String time = formatRelativeTime(post.getCreatedAt());
        if (post.getUpdatedAt() - post.getCreatedAt() > 1000 && post.getCreatedAt() > 0) {
            time += "  ·  Đã chỉnh sửa";
        }
        timeLabel.setText(time);

        String subject = valueOrDefault(post.getSubject(), "Chung");
        tagLabel.setText(subjectIcon(subject) + "  " + subject);
        titleLabel.setText("<html>" + escapeHtml(valueOrDefault(post.getTitle(), "Bài viết")) + "</html>");
        bodyLabel.setText(
                "<html><div style='width:620px'>"
                        + escapeHtml(valueOrDefault(post.getContent(), ""))
                        + "</div></html>"
        );
    }

    
    public void updatePost(PostDTO updated) {
        if (updated == null || updated.getId() != post.getId()) {
            return;
        }
        post = updated;
        likeCount = Math.max(0, updated.getLikeCount());
        liked = updated.isLikedByCurrentUser();
        updateLikeButton();
        setCommentCount(updated.getCommentCount());
        showPostContent();
        refreshPermissions();
        revalidate();
        repaint();
    }

    
    public void refreshPermissions() {
        moreButton.setVisible(canEdit() || canDelete());
    }

    private boolean canEdit() {
        long currentUserId = CurrentUser.getUserId();
        return currentUserId > 0 && post.getAuthorId() == currentUserId;
    }

    private boolean canDelete() {
        return canEdit() || CurrentUser.canModerateContent();
    }

    private void showPostMenu() {
        JPopupMenu menu = new JPopupMenu();
        if (canEdit()) {
            JMenuItem edit = new JMenuItem(
                    "Chỉnh sửa bài viết",
                    MainTheme.svgIcon(MainTheme.IconType.EDIT, 16, MainTheme.NAVY)
            );
            edit.addActionListener(event -> {
                if (editListener != null) editListener.accept(post);
            });
            menu.add(edit);
        }
        if (canDelete()) {
            JMenuItem delete = new JMenuItem("Xóa bài viết");
            delete.setForeground(MainTheme.DANGER);
            delete.addActionListener(event -> {
                if (deleteListener != null) deleteListener.accept(post);
            });
            menu.add(delete);
        }
        if (menu.getComponentCount() > 0) {
            menu.show(moreButton, 0, moreButton.getHeight());
        }
    }

    private void addAttachments(List<PostAttachmentDTO> attachments) {
        List<PostAttachmentDTO> safeAttachments = attachments == null
                ? Collections.emptyList()
                : attachments;

        for (PostAttachmentDTO attachment : safeAttachments) {
            if (attachment == null || attachment.getId() <= 0) {
                continue;
            }

            JComponent component;
            if (isImageAttachment(
                    attachment.getOriginalName(),
                    attachment.getMimeType()
            )) {
                component = createImageAttachment(attachment);
            } else {
                component = createFileAttachment(attachment);
            }

            component.setAlignmentX(Component.LEFT_ALIGNMENT);
            add(component);
            add(Box.createVerticalStrut(9));
        }
    }

    private JComponent createFileAttachment(PostAttachmentDTO attachment) {
        JPanel wrapper = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        wrapper.setOpaque(false);

        AttachmentCard fileCard = new AttachmentCard(
                valueOrEmpty(attachment.getOriginalName()),
                formatAttachmentSize(attachment.getSizeBytes()),
                resolveFileType(
                        attachment.getOriginalName(),
                        attachment.getMimeType()
                )
        );
        fileCard.setToolTipText("Nhấn để tải tệp xuống máy");
        fileCard.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent event) {
                downloadAttachment(attachment, fileCard);
            }
        });
        wrapper.add(fileCard);

        JButton downloadButton = MainTheme.textButton("Tải xuống", false);
        downloadButton.setFont(MainTheme.font(Font.BOLD, 12));
        downloadButton.addActionListener(event -> downloadAttachment(attachment, fileCard));
        wrapper.add(downloadButton);

        String fileName = attachment.getOriginalName();
        if (fileName != null && fileName.toLowerCase(Locale.ROOT).endsWith(".pdf")) {
            JButton askButton = new JButton("Hỏi AI");
            askButton.addActionListener(event -> {
                if (askAiListener != null) {
                    askAiListener.accept(attachment);
                }
            });
            wrapper.add(askButton);
        }
        return wrapper;
    }

    
    private void downloadAttachment(PostAttachmentDTO attachment, AttachmentCard card) {
        if (card.isBusy()) {
            return;
        }
        if (fileTransferClient == null) {
            card.showStatus("Không có kết nối File Server.", true);
            return;
        }

        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Lưu tệp đính kèm");
        chooser.setSelectedFile(new File(valueOrDefault(attachment.getOriginalName(), "tep-dinh-kem")));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File target = chooser.getSelectedFile();
        if (target.exists() && JOptionPane.showConfirmDialog(
                this,
                "Tệp \"" + target.getName() + "\" đã tồn tại. Ghi đè?",
                "Lưu tệp",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE
        ) != JOptionPane.YES_OPTION) {
            return;
        }

        String token = CurrentUser.getToken();
        card.showProgress(0);

        new SwingWorker<Void, Integer>() {
            @Override
            protected Void doInBackground() throws Exception {
                byte[] bytes = fileTransferClient.download(
                        attachment.getId(),
                        token,
                        (done, total) -> publish(FileTransferClient.percent(done, total))
                );
                Files.write(target.toPath(), bytes);
                return null;
            }

            @Override
            protected void process(List<Integer> chunks) {
                card.showProgress(chunks.get(chunks.size() - 1));
            }

            @Override
            protected void done() {
                try {
                    get();
                    card.showStatus("Đã lưu: " + target.getAbsolutePath(), false);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    card.showStatus("Đã hủy tải tệp.", true);
                } catch (ExecutionException exception) {
                    card.showStatus(errorMessage(exception.getCause(), "Không thể tải tệp."), true);
                }
            }
        }.execute();
    }

    private JComponent createImageAttachment(PostAttachmentDTO attachment) {
        JPanel imageContainer = new JPanel(
                new FlowLayout(FlowLayout.LEFT, 0, 0)
        );
        imageContainer.setOpaque(false);
        imageContainer.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel imageLabel = new JLabel("Đang tải ảnh... 0%");
        imageLabel.setFont(MainTheme.font(Font.PLAIN, 12));
        imageLabel.setForeground(MainTheme.MUTED);
        imageLabel.setHorizontalAlignment(SwingConstants.LEFT);
        imageLabel.setVerticalAlignment(SwingConstants.TOP);
        imageLabel.setBorder(new EmptyBorder(8, 0, 8, 0));
        imageContainer.add(imageLabel);

        if (fileTransferClient == null) {
            showImageError(imageLabel, null);
            return imageContainer;
        }

        String token = CurrentUser.getToken();
        new SwingWorker<ImageIcon, Integer>() {
            @Override
            protected ImageIcon doInBackground() throws Exception {
                byte[] bytes = fileTransferClient.download(
                        attachment.getId(),
                        token,
                        (done, total) -> publish(FileTransferClient.percent(done, total))
                );
                BufferedImage source = ImageIO.read(
                        new ByteArrayInputStream(bytes)
                );
                if (source == null) {
                    throw new IOException("Dữ liệu không phải ảnh hợp lệ");
                }
                return new ImageIcon(scaleImage(source));
            }

            @Override
            protected void process(List<Integer> chunks) {
                imageLabel.setText("Đang tải ảnh... " + chunks.get(chunks.size() - 1) + "%");
            }

            @Override
            protected void done() {
                try {
                    ImageIcon icon = get();
                    imageLabel.setText("");
                    imageLabel.setIcon(icon);
                    imageLabel.setBorder(null);
                    imageLabel.setToolTipText(attachment.getOriginalName());
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    showImageError(imageLabel, exception);
                } catch (ExecutionException exception) {
                    showImageError(imageLabel, exception.getCause());
                }

                imageContainer.revalidate();
                imageContainer.repaint();
                PostCard.this.revalidate();
                PostCard.this.repaint();
            }
        }.execute();

        return imageContainer;
    }

    private BufferedImage scaleImage(BufferedImage source) {
        double scale = Math.min(
                1.0,
                Math.min(
                        (double) MAX_IMAGE_WIDTH / source.getWidth(),
                        (double) MAX_IMAGE_HEIGHT / source.getHeight()
                )
        );

        if (scale >= 1.0) {
            return source;
        }

        int width = Math.max(1, (int) Math.round(source.getWidth() * scale));
        int height = Math.max(1, (int) Math.round(source.getHeight() * scale));
        int imageType = source.getColorModel().hasAlpha()
                ? BufferedImage.TYPE_INT_ARGB
                : BufferedImage.TYPE_INT_RGB;
        BufferedImage scaled = new BufferedImage(width, height, imageType);
        Graphics2D graphics = scaled.createGraphics();
        try {
            graphics.setRenderingHint(
                    RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BICUBIC
            );
            graphics.setRenderingHint(
                    RenderingHints.KEY_RENDERING,
                    RenderingHints.VALUE_RENDER_QUALITY
            );
            graphics.drawImage(source, 0, 0, width, height, null);
        } finally {
            graphics.dispose();
        }
        return scaled;
    }

    private void showImageError(JLabel label, Throwable throwable) {
        label.setIcon(null);
        label.setText(errorMessage(throwable, "Không thể tải ảnh."));
        label.setForeground(MainTheme.DANGER);
        if (throwable != null && throwable.getMessage() != null) {
            label.setToolTipText(throwable.getMessage());
        }
    }

    private JComponent createHeader() {
        JPanel header = new JPanel(new BorderLayout(10, 0));
        header.setOpaque(false);
        header.setAlignmentX(Component.LEFT_ALIGNMENT);
        header.setMaximumSize(new Dimension(Integer.MAX_VALUE, 52));

        JPanel identity = new JPanel();
        identity.setOpaque(false);
        identity.setLayout(new BoxLayout(identity, BoxLayout.Y_AXIS));
        authorLabel.setFont(MainTheme.font(Font.BOLD, 14));
        authorLabel.setForeground(MainTheme.NAVY);
        timeLabel.setFont(MainTheme.font(Font.PLAIN, 11));
        timeLabel.setForeground(MainTheme.MUTED);
        identity.add(authorLabel);
        identity.add(Box.createVerticalStrut(3));
        identity.add(timeLabel);

        MouseAdapter openAuthor = new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent event) {
                if (authorListener != null && post.getAuthorId() > 0) {
                    authorListener.accept(post.getAuthorId());
                }
            }
        };
        Cursor hand = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR);
        avatar.setCursor(hand);
        authorLabel.setCursor(hand);
        avatar.setToolTipText("Xem trang cá nhân");
        authorLabel.setToolTipText("Xem trang cá nhân");
        avatar.addMouseListener(openAuthor);
        authorLabel.addMouseListener(openAuthor);

        JPanel person = new JPanel(new BorderLayout(10, 0));
        person.setOpaque(false);
        person.add(avatar, BorderLayout.WEST);
        person.add(identity, BorderLayout.CENTER);

        tagLabel.setOpaque(true);
        tagLabel.setBackground(new Color(225, 248, 242));
        tagLabel.setForeground(MainTheme.TEAL_DARK);
        tagLabel.setFont(MainTheme.font(Font.BOLD, 12));
        tagLabel.setBorder(new EmptyBorder(7, 13, 7, 13));
        header.add(person, BorderLayout.CENTER);
        header.add(tagLabel, BorderLayout.EAST);
        return header;
    }

    private JComponent createActions() {
        JPanel actions = new JPanel(new BorderLayout());
        actions.setOpaque(false);
        actions.setAlignmentX(Component.LEFT_ALIGNMENT);
        actions.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        left.setOpaque(false);
        left.add(likeButton);
        left.add(commentButton);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        right.setOpaque(false);
        right.add(moreButton);
        actions.add(left, BorderLayout.WEST);
        actions.add(right, BorderLayout.EAST);
        return actions;
    }

    private JButton action(MainTheme.IconType type, String text) {
        JButton button = new JButton(
                text,
                MainTheme.svgIcon(type, 18, MainTheme.NAVY)
        );
        button.setFont(MainTheme.font(Font.PLAIN, 12));
        button.setForeground(MainTheme.NAVY);
        button.setBorder(new EmptyBorder(3, 5, 3, 8));
        button.setContentAreaFilled(false);
        button.setFocusPainted(false);
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return button;
    }

    private static String resolveFileType(String fileName, String mimeType) {
        String mime = mimeType == null
                ? ""
                : mimeType.toLowerCase(Locale.ROOT);
        String name = fileName == null
                ? ""
                : fileName.toLowerCase(Locale.ROOT);

        if (mime.equals("application/pdf") || name.endsWith(".pdf")) return "PDF";
        if (mime.contains("wordprocessingml") || name.endsWith(".docx")) return "DOCX";
        if (mime.equals("application/msword") || name.endsWith(".doc")) return "DOC";
        if (mime.contains("spreadsheetml") || name.endsWith(".xlsx")) return "XLSX";
        if (mime.equals("application/vnd.ms-excel") || name.endsWith(".xls")) return "XLS";
        if (mime.contains("presentationml") || name.endsWith(".pptx")) return "PPTX";
        if (mime.startsWith("image/")
                || name.matches(".*\\.(png|jpg|jpeg|gif|webp)$")) return "IMAGE";
        if (name.endsWith(".zip")) return "ZIP";
        if (name.endsWith(".rar")) return "RAR";
        if (name.endsWith(".txt")) return "TXT";
        return "FILE";
    }

    private static boolean isImageAttachment(String fileName, String mimeType) {
        return "IMAGE".equals(resolveFileType(fileName, mimeType));
    }

    public static String formatAttachmentSize(long bytes) {
        if (bytes < 1024) return Math.max(0, bytes) + " B";
        if (bytes < 1024L * 1024) {
            return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
        }
        return String.format(
                Locale.ROOT,
                "%.1f MB",
                bytes / (1024.0 * 1024.0)
        );
    }

    
    public static String formatRelativeTime(long timestamp) {
        if (timestamp <= 0) return "Vừa xong";
        Instant created = Instant.ofEpochMilli(timestamp);
        Instant now = Instant.now();
        if (created.isAfter(now)) return "Vừa xong";

        Duration duration = Duration.between(created, now);
        long minutes = duration.toMinutes();
        if (minutes < 1) return "Vừa xong";
        if (minutes < 60) return minutes + " phút trước";
        long hours = duration.toHours();
        if (hours < 24) return hours + " giờ trước";
        long days = duration.toDays();
        if (days < 7) return days + " ngày trước";
        return created.atZone(ZoneId.systemDefault()).toLocalDate().format(DATE);
    }

    private static String subjectIcon(String subject) {
        String normalized = subject.toLowerCase(Locale.ROOT);
        if (normalized.contains("lập trình")) return "</>";
        if (normalized.equals("ai") || normalized.contains("trí tuệ")) return "AI";
        if (normalized.contains("toán")) return "∑";
        if (normalized.contains("nhật")) return "あ";
        return "#";
    }

    private static String authorName(PostDTO post) {
        return valueOrDefault(post.getAuthorName(), "Người dùng StudyConnect");
    }

    private static String errorMessage(Throwable throwable, String fallback) {
        if (throwable == null || throwable.getMessage() == null || throwable.getMessage().isBlank()) {
            return fallback;
        }
        return throwable.getMessage();
    }

    private static String valueOrDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private static String valueOrEmpty(String value) {
        return value == null ? "" : value;
    }

    public long getPostId() {
        return post.getId();
    }

    public long getAuthorId() {
        return post.getAuthorId();
    }

    public PostDTO getPost() {
        return post;
    }

    
    public void setAuthor(String name, String avatarUrl) {
        if (name != null && !name.isBlank()) {
            post.setAuthorName(name.trim());
        }
        post.setAuthorAvatarUrl(avatarUrl);
        authorLabel.setText(authorName(post));
        avatar.setAvatar(post.getAuthorId(), avatarUrl);
    }

    public void setAskAiListener(Consumer<PostAttachmentDTO> listener) {
        this.askAiListener = listener;
    }

    public void setEditListener(Consumer<PostDTO> listener) {
        this.editListener = listener;
    }

    public void setDeleteListener(Consumer<PostDTO> listener) {
        this.deleteListener = listener;
    }

    public void setAuthorListener(LongConsumer listener) {
        this.authorListener = listener;
    }

    public void addCommentListener(ActionListener listener) {
        if (listener != null) {
            commentButton.addActionListener(listener);
        }
    }

    public void addLikeListener(ActionListener listener) {
        if (listener != null) {
            likeButton.addActionListener(listener);
        }
    }

    public boolean isLiked() {
        return liked;
    }

    public void setLikeState(boolean liked, int likeCount) {
        this.liked = liked;
        this.likeCount = Math.max(0, likeCount);
        post.setLikedByCurrentUser(liked);
        post.setLikeCount(this.likeCount);
        updateLikeButton();
    }

    public void setLikeCount(int likeCount) {
        this.likeCount = Math.max(0, likeCount);
        post.setLikeCount(this.likeCount);
        updateLikeButton();
    }

    public void setLikeLoading(boolean loading) {
        likeButton.setEnabled(!loading);
        if (loading) {
            likeButton.setText("Đang cập nhật...");
        } else {
            updateLikeButton();
        }
    }

    
    public void setDeleting(boolean deleting) {
        moreButton.setEnabled(!deleting);
        likeButton.setEnabled(!deleting);
        commentButton.setEnabled(!deleting);
        moreButton.setToolTipText(deleting ? "Đang xóa bài viết..." : "Tùy chọn bài viết");
    }

    private void updateLikeButton() {
        Color color = liked ? new Color(24, 119, 242) : MainTheme.NAVY;
        likeButton.setText("Thích (" + likeCount + ")");
        likeButton.setForeground(color);
        likeButton.setIcon(
                MainTheme.svgIcon(MainTheme.IconType.LIKE, 18, color)
        );
    }

    public void setCommentCount(int commentCount) {
        this.commentCount = Math.max(0, commentCount);
        post.setCommentCount(this.commentCount);
        commentButton.setText("Bình luận (" + this.commentCount + ")");
    }

    private String escapeHtml(String value) {
        if (value == null) return "";
        return value
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;")
                .replace("\n", "<br>");
    }
}
