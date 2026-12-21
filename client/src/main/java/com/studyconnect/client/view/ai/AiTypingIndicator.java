package com.studyconnect.client.view.ai;

import com.studyconnect.client.view.component.MainTheme;

import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.AlphaComposite;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.HierarchyEvent;
import java.awt.geom.Ellipse2D;
import java.util.function.BooleanSupplier;

final class AiTypingIndicator extends JComponent {
    private static final long CYCLE_NANOS = 1_200_000_000L;
    private static final long PULSE_NANOS = 600_000_000L;
    private static final long DOT_DELAY_NANOS = 160_000_000L;
    private final BooleanSupplier pending;
    private final Timer timer;
    private long startedAt;

    AiTypingIndicator(BooleanSupplier pending) {
        this.pending = pending;
        setOpaque(false);
        setPreferredSize(new Dimension(48, 26));
        setMinimumSize(getPreferredSize());
        setMaximumSize(getPreferredSize());
        timer = new Timer(16, event -> {
            if (!isShowing() || !this.pending.getAsBoolean()) stopAnimation();
            else repaint();
        });
        timer.setCoalesce(true);
        addHierarchyListener(event -> {
            if ((event.getChangeFlags() & (HierarchyEvent.SHOWING_CHANGED
                    | HierarchyEvent.DISPLAYABILITY_CHANGED)) != 0) syncAnimation();
        });
    }

    @Override
    public void addNotify() {
        super.addNotify();
        syncAnimation();
    }

    @Override
    public void removeNotify() {
        stopAnimation();
        super.removeNotify();
    }

    private void syncAnimation() {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(this::syncAnimation);
            return;
        }
        if (isShowing() && pending.getAsBoolean()) {
            if (!timer.isRunning()) {
                startedAt = System.nanoTime();
                timer.start();
            }
        } else stopAnimation();
    }

    private void stopAnimation() {
        if (SwingUtilities.isEventDispatchThread()) timer.stop();
        else SwingUtilities.invokeLater(timer::stop);
    }

    boolean isAnimating() {
        return timer.isRunning();
    }

    static float intensity(long elapsedNanos, int dot) {
        long phase = Math.floorMod(elapsedNanos - dot * DOT_DELAY_NANOS, CYCLE_NANOS);
        if (phase >= PULSE_NANOS) return 0;
        return (float) ((1 - Math.cos(2 * Math.PI * phase / PULSE_NANOS)) / 2);
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(MainTheme.TEAL);
            long elapsed = System.nanoTime() - startedAt;
            for (int dot = 0; dot < 3; dot++) {
                float pulse = intensity(elapsed, dot);
                g.setComposite(AlphaComposite.SrcOver.derive(0.3f + 0.7f * pulse));
                g.fill(new Ellipse2D.Float(5 + dot * 15, 12 - pulse * 3, 7, 7));
            }
        } finally {
            g.dispose();
        }
    }
}
