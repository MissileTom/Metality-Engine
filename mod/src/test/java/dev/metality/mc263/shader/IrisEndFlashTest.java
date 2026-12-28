package dev.metality.mc263.shader;

import dev.metality.shader.legacy.IrisUniformLayout;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class IrisEndFlashTest {
    @Test void positionAndPreviousIntensityShareAnUnusedFrameColumn() {
        assertEquals(2192, IrisUniformLayout.FRAME_UBO_BYTES);
        assertEquals("(_m_reservedMat0[0].xyz)", IrisUniformLayout.standardUniformMacro("endFlashPosition"));
        assertEquals("(_m_reservedMat0[0].w)", IrisUniformLayout.standardUniformMacro("previousEndFlashIntensity"));
    }

    @Test void matchesIrisFlashNearTheYawBoundary() {
        var flash = new IrisEndFlash();
        var view = new Matrix4f().rotationX((float) Math.toRadians(25)).rotateY((float) Math.toRadians(360));
        flash.sample(view, -59.709076f, -1.1438904f, 1);
        assertEquals(1.9881625f, flash.direction.x, .0001f);
        assertEquals(-33.818466f, flash.direction.y, .0001f);
        assertEquals(94.086975f, flash.direction.z, .0001f);
    }

    @Test void matchesAboveHorizonAnglesAndIgnoresCameraTranslation() {
        var flash = new IrisEndFlash();
        var view = new Matrix4f().translation(8, 4, -3);
        flash.sample(view, -60, 0, .3f);
        assertEquals(8.71557f, flash.direction.y, .0001f);
        assertEquals(99.61947f, flash.direction.z, .0001f);
        assertEquals(0, flash.previous);
        flash.sample(view, 10, 90, .7f);
        assertEquals(-50, flash.direction.x, .0001f);
        assertEquals(86.60254f, flash.direction.y, .0001f);
        assertEquals(.3f, flash.previous);
        assertEquals(.7f, flash.current);
        flash.reset();
        assertEquals(0, flash.direction.length());
        assertEquals(0, flash.current);
        assertEquals(0, flash.previous);
    }
}
