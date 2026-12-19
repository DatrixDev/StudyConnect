package com.studyconnect.client.view.call;

import com.github.sarxos.webcam.Webcam;
import com.github.sarxos.webcam.WebcamResolution;

import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;


public final class CameraCapture implements AutoCloseable {
    public static final String OPEN_FAILED = "Không mở được camera";

    private static final long OPEN_TIMEOUT_MILLIS = 5000;
    private static final long CAPTURE_INTERVAL_MILLIS = 1000 / 12;

    private final Consumer<BufferedImage> onFrame;
    private final Consumer<String> onError;
    private final AtomicReference<BufferedImage> latestFrame = new AtomicReference<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "camera-capture");
        thread.setDaemon(true);
        return thread;
    });

    private Session current;
    private boolean closed;

    
    public CameraCapture(Consumer<BufferedImage> onFrame, Consumer<String> onError) {
        this.onFrame = onFrame;
        this.onError = onError;
    }

    
    public synchronized void start() {
        if (closed || current != null) return;
        Session session = new Session();
        try {
            worker.execute(() -> capture(session));
            current = session;
        } catch (RejectedExecutionException ignored) {
        }
    }

    
    public synchronized void stop() {
        if (current != null) {
            current.running = false;
            current = null;
        }
        latestFrame.set(null);
    }

    
    public BufferedImage takeFrame() {
        return prepareOutgoingFrame(latestFrame.getAndSet(null));
    }

    
    static BufferedImage prepareOutgoingFrame(BufferedImage source) {
        if (source == null) return null;
        BufferedImage outgoing = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = outgoing.createGraphics();
        try {
            graphics.drawImage(source, source.getWidth(), 0, -source.getWidth(), source.getHeight(), null);
        } finally {
            graphics.dispose();
        }
        return outgoing;
    }

    @Override
    public synchronized void close() {
        if (closed) return;
        closed = true;
        stop();
        worker.shutdown();
    }

    private void capture(Session session) {
        Webcam webcam = null;
        try {
            if (!session.running) return;
            webcam = Webcam.getDefault(OPEN_TIMEOUT_MILLIS);
            if (webcam == null) {
                fail(session, null);
                return;
            }
            chooseViewSize(webcam);
            if (!webcam.open()) {
                fail(session, null);
                return;
            }
            while (session.running) {
                BufferedImage image = webcam.getImage();
                if (image != null && session.running) {
                    latestFrame.set(image);
                    onFrame.accept(image);
                }
                Thread.sleep(CAPTURE_INTERVAL_MILLIS);
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        } catch (Throwable error) {
            fail(session, error);
        } finally {
            if (webcam != null) {
                try {
                    webcam.close();
                } catch (Throwable error) {
                    System.err.println("Không đóng được camera: " + error);
                }
            }
            latestFrame.set(null);
        }
    }

    private void fail(Session session, Throwable error) {
        if (error != null) System.err.println(OPEN_FAILED + ": " + error);
        if (session.running) onError.accept(OPEN_FAILED);
    }

    
    private static void chooseViewSize(Webcam webcam) {
        if (webcam.isOpen()) return;
        Dimension[] supported = webcam.getViewSizes();
        if (supported == null) return;
        for (Dimension wanted : new Dimension[]{WebcamResolution.QVGA.getSize(), WebcamResolution.VGA.getSize()}) {
            for (Dimension size : supported) {
                if (wanted.equals(size)) {
                    webcam.setViewSize(wanted);
                    return;
                }
            }
        }
    }

    private static final class Session {
        private volatile boolean running = true;
    }
}
