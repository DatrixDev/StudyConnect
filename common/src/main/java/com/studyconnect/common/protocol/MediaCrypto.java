package com.studyconnect.common.protocol;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Mã hóa media UDP (spec §31) bằng AES-256-GCM chuẩn của JDK, không tự chế thuật toán.
 *
 * <ul>
 *   <li>Khóa 32 byte ngẫu nhiên cho mỗi cuộc gọi, do Server tạo và gửi qua kênh TCP (nên bật TLS để khóa không đi dạng rõ).</li>
 *   <li>Gói mã hóa: {@code tiền tố dạng rõ || nonce(12) || bản mã || tag(16)}. Tiền tố là phần relay cần đọc (callId
 *       của cuộc gọi 1–1, header của gói nhóm) và được xác thực bằng AAD cùng với kênh (thoại/video), nên không thể
 *       sửa tiền tố hay chuyển gói thoại sang kênh video.</li>
 *   <li>Nonce = 4 byte ngẫu nhiên của luồng gửi || bộ đếm 8 byte tăng dần: không lặp nonce với cùng khóa, kể cả khi
 *       một người rời rồi vào lại cuộc gọi (luồng mới có 4 byte ngẫu nhiên mới).</li>
 *   <li>Chống replay: bên nhận giữ cửa sổ trượt {@value #REPLAY_WINDOW} gói cho từng luồng gửi; gói trùng hoặc quá cũ
 *       bị bỏ. Chỉ ghi nhận số thứ tự sau khi tag hợp lệ, nên gói giả không làm hỏng cửa sổ.</li>
 * </ul>
 * Một đối tượng dùng cho một kênh của một người tham gia; mã hóa và giải mã an toàn khi gọi từ hai luồng khác nhau.
 */
public final class MediaCrypto {
    public static final int KEY_BYTES = 32;
    public static final int NONCE_BYTES = 12;
    public static final int TAG_BYTES = 16;
    public static final int OVERHEAD = NONCE_BYTES + TAG_BYTES;
    public static final int REPLAY_WINDOW = 1024;
    public static final byte CHANNEL_AUDIO = 'A';
    public static final byte CHANNEL_VIDEO = 'V';
    static final int MAX_STREAMS = 64;

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";

    private final SecretKeySpec key;
    private final int salt;
    private final AtomicLong counter = new AtomicLong();
    private final ThreadLocal<Cipher> ciphers = ThreadLocal.withInitial(MediaCrypto::newCipher);
    private final Map<StreamKey, ReplayWindow> windows = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<StreamKey, ReplayWindow> eldest) {
            return size() > MAX_STREAMS;
        }
    };

    private MediaCrypto(byte[] key) {
        this.key = new SecretKeySpec(key, "AES");
        this.salt = RANDOM.nextInt();
    }

    /** Khóa mới cho một cuộc gọi, dạng Base64 để đặt vào DTO. */
    public static String newKey() {
        byte[] key = new byte[KEY_BYTES];
        RANDOM.nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }

    /** {@code null} khi cuộc gọi không mã hóa (Server cũ hoặc có người dùng Client cũ). */
    public static MediaCrypto fromKey(String base64Key) {
        if (base64Key == null || base64Key.isBlank()) return null;
        byte[] key;
        try {
            key = Base64.getDecoder().decode(base64Key.trim());
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Khóa media không hợp lệ");
        }
        if (key.length != KEY_BYTES) throw new IllegalArgumentException("Khóa media phải dài " + KEY_BYTES + " byte");
        return new MediaCrypto(key);
    }

    /** AAD mặc định: tiền tố của gói và kênh. */
    public static byte[] aad(byte[] packet, int offset, int prefixLength, byte channel) {
        byte[] aad = new byte[prefixLength + 1];
        System.arraycopy(packet, offset, aad, 0, prefixLength);
        aad[prefixLength] = channel;
        return aad;
    }

    /**
     * Mã hóa {@code packet[prefixLength, length)}; tiền tố giữ dạng rõ để relay đọc được.
     *
     * @return gói mới {@code tiền tố || nonce || bản mã || tag}
     */
    public byte[] seal(byte[] packet, int length, int prefixLength, byte[] aad) {
        if (prefixLength < 0 || length < prefixLength || length > packet.length) {
            throw new IllegalArgumentException("Gói media không hợp lệ");
        }
        byte[] nonce = ByteBuffer.allocate(NONCE_BYTES).putInt(salt).putLong(counter.getAndIncrement()).array();
        byte[] sealed = new byte[length + OVERHEAD];
        System.arraycopy(packet, 0, sealed, 0, prefixLength);
        System.arraycopy(nonce, 0, sealed, prefixLength, NONCE_BYTES);
        try {
            Cipher cipher = ciphers.get();
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BYTES * 8, nonce));
            cipher.updateAAD(aad);
            cipher.doFinal(packet, prefixLength, length - prefixLength, sealed, prefixLength + NONCE_BYTES);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Không mã hóa được gói media", exception);
        }
        return sealed;
    }

    /**
     * Giải mã gói do {@link #seal} tạo.
     *
     * @param stream định danh người gửi (0 cho cuộc gọi 1–1, userId cho cuộc gọi nhóm)
     * @return {@code tiền tố || bản rõ}, hoặc {@code null} nếu gói sai tag, sai AAD, trùng hoặc quá cũ
     */
    public byte[] open(long stream, byte[] data, int offset, int length, int prefixLength, byte[] aad) {
        if (length < prefixLength + OVERHEAD) return null;
        ByteBuffer nonceView = ByteBuffer.wrap(data, offset + prefixLength, NONCE_BYTES);
        int senderSalt = nonceView.getInt();
        long sequence = nonceView.getLong();
        if (sequence < 0) return null;
        StreamKey streamKey = new StreamKey(stream, senderSalt);
        synchronized (windows) {
            ReplayWindow window = windows.get(streamKey);
            if (window != null && !window.fresh(sequence)) return null;
        }
        byte[] plain = new byte[length - OVERHEAD];
        System.arraycopy(data, offset, plain, 0, prefixLength);
        try {
            Cipher cipher = ciphers.get();
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BYTES * 8, data,
                    offset + prefixLength, NONCE_BYTES));
            cipher.updateAAD(aad);
            cipher.doFinal(data, offset + prefixLength + NONCE_BYTES, length - prefixLength - NONCE_BYTES,
                    plain, prefixLength);
        } catch (GeneralSecurityException exception) {
            return null;
        }
        synchronized (windows) {
            ReplayWindow window = windows.computeIfAbsent(streamKey, ignored -> new ReplayWindow());
            if (!window.mark(sequence)) return null;
        }
        return plain;
    }

    private static Cipher newCipher() {
        try {
            return Cipher.getInstance(TRANSFORMATION);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("JDK không hỗ trợ " + TRANSFORMATION, exception);
        }
    }

    private record StreamKey(long stream, int salt) {
    }

    /** Cửa sổ trượt kiểu IPsec/DTLS: nhận gói mới hơn, hoặc gói trễ trong cửa sổ chưa từng nhận. */
    static final class ReplayWindow {
        private final boolean[] seen = new boolean[REPLAY_WINDOW];
        private long highest = -1;

        boolean fresh(long sequence) {
            if (sequence > highest) return true;
            if (highest - sequence >= REPLAY_WINDOW) return false;
            return !seen[(int) (sequence % REPLAY_WINDOW)];
        }

        boolean mark(long sequence) {
            if (!fresh(sequence)) return false;
            if (sequence > highest) {
                long clearFrom = Math.max(highest + 1, sequence - REPLAY_WINDOW + 1);
                for (long index = clearFrom; index <= sequence; index++) {
                    seen[(int) (index % REPLAY_WINDOW)] = false;
                }
                highest = sequence;
            }
            seen[(int) (sequence % REPLAY_WINDOW)] = true;
            return true;
        }
    }
}
