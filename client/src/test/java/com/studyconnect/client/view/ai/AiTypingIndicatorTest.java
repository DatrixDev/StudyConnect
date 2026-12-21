package com.studyconnect.client.view.ai;

import com.studyconnect.common.dto.AiMessageDTO;
import org.junit.jupiter.api.Test;

import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.Component;
import java.awt.Container;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class AiTypingIndicatorTest {
    @Test
    void pulsesFollowEachOtherAndStayBounded() {
        for (int dot = 0; dot < 3; dot++) {
            long peak = 300_000_000L + dot * 160_000_000L;
            assertEquals(1f, AiTypingIndicator.intensity(peak, dot), 0.001f);
            for (int other = 0; other < 3; other++) {
                if (other != dot) assertTrue(AiTypingIndicator.intensity(peak, other) < 0.6f);
            }
        }
        for (long elapsed = 0; elapsed < 2_400_000_000L; elapsed += 16_000_000L) {
            for (int dot = 0; dot < 3; dot++) {
                float value = AiTypingIndicator.intensity(elapsed, dot);
                assertTrue(value >= 0 && value <= 1);
                assertTrue(Math.abs(value - AiTypingIndicator.intensity(elapsed + 16_000_000L, dot)) < 0.1f);
            }
        }
    }

    @Test
    void animationOnlyRunsWhileShowingAndReleasesTimerOnRemoval() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AiTypingIndicator indicator = new AiTypingIndicator(() -> true);
            JPanel host = new JPanel();
            host.add(indicator);
            assertFalse(indicator.isAnimating());
            try {
                host.addNotify();
                assertTrue(indicator.isAnimating());
                host.setVisible(false);
                assertFalse(indicator.isAnimating());
                host.setVisible(true);
                assertTrue(indicator.isAnimating());
                host.remove(indicator);
                assertFalse(indicator.isAnimating());
                host.add(indicator);
                assertTrue(indicator.isAnimating());
            } finally {
                host.removeNotify();
            }
            assertFalse(indicator.isAnimating());
        });
    }

    @Test
    void terminalMessageStatesStopAnimationWithoutWaitingForAnotherRender() throws Exception {
        for (String state : new String[]{AiMessageDTO.COMPLETED, AiMessageDTO.FAILED, AiMessageDTO.CANCELLED}) {
            JPanel[] host = new JPanel[1];
            AiTypingIndicator[] indicator = new AiTypingIndicator[1];
            AtomicBoolean stopped = new AtomicBoolean();
            CountDownLatch checked = new CountDownLatch(1);
            SwingUtilities.invokeAndWait(() -> {
                AiMessageDTO message = new AiMessageDTO();
                message.setRole(AiMessageDTO.ROLE_ASSISTANT);
                message.setStatus(AiMessageDTO.PENDING);
                AiMessageView view = new AiMessageView(message, false, null);
                indicator[0] = view.typingIndicator();
                assertNotNull(indicator[0]);
                assertFalse(containsProgressBar(view));
                host[0] = new JPanel();
                host[0].add(view);
                host[0].addNotify();
                assertTrue(indicator[0].isAnimating());
                message.setStatus(state);
                Timer check = new Timer(100, event -> {
                    stopped.set(!indicator[0].isAnimating());
                    checked.countDown();
                });
                check.setRepeats(false);
                check.start();
            });
            try {
                assertTrue(checked.await(3, TimeUnit.SECONDS));
                assertTrue(stopped.get(), state);
            } finally {
                SwingUtilities.invokeAndWait(() -> host[0].removeNotify());
            }
        }
    }

    @Test
    void rerenderAndCompletionDoNotLeaveOldTimersRunning() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AiChatPanel panel = new AiChatPanel(() -> { });
            JPanel host = new JPanel();
            host.add(panel);
            List<AiTypingIndicator> replaced = new ArrayList<>();
            try {
                host.addNotify();
                for (int i = 0; i < 12; i++) {
                    AiMessageDTO pending = new AiMessageDTO();
                    pending.setRole(AiMessageDTO.ROLE_ASSISTANT);
                    pending.setStatus(AiMessageDTO.PENDING);
                    panel.renderServerMessages(List.of(pending), null, false, -1);
                    AiTypingIndicator current = panel.messageViews().get(0).typingIndicator();
                    assertTrue(current.isAnimating());
                    replaced.forEach(old -> assertFalse(old.isAnimating()));
                    replaced.add(current);
                }
                AiMessageDTO completed = new AiMessageDTO();
                completed.setRole(AiMessageDTO.ROLE_ASSISTANT);
                completed.setStatus(AiMessageDTO.COMPLETED);
                completed.setContent("Đã trả lời.");
                panel.renderServerMessages(List.of(completed), null, false, -1);
                replaced.forEach(old -> assertFalse(old.isAnimating()));
                assertNull(panel.messageViews().get(0).typingIndicator());
            } finally {
                host.removeNotify();
            }
        });
    }

    private static boolean containsProgressBar(Container container) {
        for (Component child : container.getComponents()) {
            if (child instanceof JProgressBar) return true;
            if (child instanceof Container nested && containsProgressBar(nested)) return true;
        }
        return false;
    }
}
