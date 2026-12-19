package com.studyconnect.client.view.call;

import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.image.BufferedImage;

import static org.junit.jupiter.api.Assertions.*;

class CameraCaptureTest {
    @Test
    void outgoingFrameMatchesMirroredPreviewWithoutTurningImageUpsideDown() {
        BufferedImage source = new BufferedImage(3, 2, BufferedImage.TYPE_INT_RGB);
        source.setRGB(0, 0, Color.RED.getRGB());
        source.setRGB(2, 0, Color.BLUE.getRGB());
        source.setRGB(0, 1, Color.GREEN.getRGB());
        source.setRGB(2, 1, Color.YELLOW.getRGB());
        BufferedImage outgoing = CameraCapture.prepareOutgoingFrame(source);
        assertEquals(Color.BLUE.getRGB(), outgoing.getRGB(0, 0));
        assertEquals(Color.RED.getRGB(), outgoing.getRGB(2, 0));
        assertEquals(Color.YELLOW.getRGB(), outgoing.getRGB(0, 1));
        assertEquals(Color.GREEN.getRGB(), outgoing.getRGB(2, 1));
        assertEquals(source.getWidth(), outgoing.getWidth());
        assertEquals(source.getHeight(), outgoing.getHeight());
    }

    @Test
    void preparingOutgoingFrameDoesNotChangeCameraImageUsedByPreview() {
        BufferedImage source = new BufferedImage(2, 1, BufferedImage.TYPE_INT_RGB);
        source.setRGB(0, 0, Color.RED.getRGB());
        source.setRGB(1, 0, Color.BLUE.getRGB());
        BufferedImage first = CameraCapture.prepareOutgoingFrame(source);
        BufferedImage second = CameraCapture.prepareOutgoingFrame(source);
        assertNotSame(source, first);
        assertEquals(Color.RED.getRGB(), source.getRGB(0, 0));
        assertEquals(Color.BLUE.getRGB(), source.getRGB(1, 0));
        assertEquals(first.getRGB(0, 0), second.getRGB(0, 0));
        assertEquals(first.getRGB(1, 0), second.getRGB(1, 0));
    }

    @Test
    void noCameraFrameDoesNotCreateAnOutgoingImage() {
        assertNull(CameraCapture.prepareOutgoingFrame(null));
    }
}
