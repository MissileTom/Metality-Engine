package dev.metality.mc263.shader;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class SectionEmissionTest {
    @Test void preservesPositionAndSeparatesAllLightLevels() {
        int xyz = 0x00fd7307;
        assertEquals(xyz, SectionEmission.pack(xyz));
        SectionEmission.compile(() -> {
            for (int emission = 0; emission <= 15; emission++) {
                SectionEmission.set(emission);
                int face = SectionEmission.pack(xyz);
                int channels = (SectionEmission.pack(0xfd) << 16)
                        | (SectionEmission.pack(0x73) << 8) | SectionEmission.pack(7);
                assertEquals(face, channels);
                assertEquals(xyz, face & 0x00ffffff);
                assertEquals(emission, face >>> 24);
            }
            SectionEmission.set(0);
            assertEquals(xyz, SectionEmission.pack(xyz));
            return null;
        });
    }

    @Test void nestedAndFailedCompilesCannotLeakEmission() {
        SectionEmission.set(9);
        assertEquals(0, SectionEmission.pack(0));
        SectionEmission.compile(() -> {
            SectionEmission.set(7);
            assertThrows(IllegalStateException.class, () -> SectionEmission.compile(() -> {
                assertEquals(0, SectionEmission.pack(0));
                SectionEmission.set(14);
                throw new IllegalStateException("cancelled");
            }));
            assertEquals(7 << 24, SectionEmission.pack(0));
            return null;
        });
        assertEquals(0, SectionEmission.pack(0));
    }
}
