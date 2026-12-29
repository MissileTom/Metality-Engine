package dev.metality.shader.legacy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.metality.shader.legacy.LegacyIrisPackLoader.PreparedPack;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class PreparedPackCacheTest {
    @TempDir Path pack;
    private final PreparedPackCache cache = new PreparedPackCache();
    private int prepared;

    @BeforeEach
    void writePack() throws Exception {
        Path shaders = Files.createDirectories(pack.resolve("shaders/lib"));
        Files.writeString(shaders.resolve("tint.glsl"), "const float tint = 0.25;\n");
        for (int id : new int[]{-1, 0, 1}) {
            Path world = Files.createDirectories(pack.resolve("shaders/world" + id));
            Files.writeString(world.resolve("final.fsh"), """
                    #define BRIGHT 1 //[1 2 3]
                    #include "/lib/tint.glsl"
                    uniform sampler2D colortex0;
                    varying vec2 texcoord;
                    void main() { gl_FragColor = texture2D(colortex0, texcoord) * tint * float(BRIGHT) + float(%d); }
                    """.formatted(id));
        }
    }

    private PreparedPack visit(int dimension, Map<String, String> options) throws Exception {
        return visit(pack, dimension, options);
    }

    private PreparedPack visit(Path pack, int dimension, Map<String, String> options) throws Exception {
        try (var archive = ShaderPackArchive.open(pack); var workers = new PassWorkers(2)) {
            return cache.resolve(pack, options, dimension, () -> {
                prepared++;
                return LegacyIrisPackLoader.prepareAll(archive, options, dimension, workers);
            });
        }
    }

    private static List<String> text(PreparedPack pack) {
        return pack.passes().stream().map(p -> p.fsSolid().preprocessedGlsl()).toList();
    }

    @Test
    void returningToADimensionReusesItsText() throws Exception {
        var home = visit(0, Map.of());
        var nether = visit(-1, Map.of());
        var end = visit(1, Map.of());
        assertNotEquals(text(home), text(nether));
        assertNotEquals(text(home), text(end));
        assertSame(home, visit(0, Map.of()));
        assertSame(nether, visit(-1, Map.of()));
        assertSame(end, visit(1, Map.of()));
        assertEquals(3, prepared);
        cache.clear();
        assertEquals(text(home), text(visit(0, Map.of())));
        assertEquals(4, prepared);
    }

    @Test
    void anOptionChangeOrAnEditedIncludePreparesAgain() throws Exception {
        var plain = visit(0, Map.of());
        assertNotEquals(text(plain), text(visit(0, Map.of("BRIGHT", "3"))));
        Files.writeString(pack.resolve("shaders/lib/tint.glsl"), "const float tint = 0.125;\n");
        var edited = visit(0, Map.of());
        assertNotSame(plain, edited);
        assertNotEquals(text(plain), text(edited));
    }

    @Test
    void anEditBehindALinkedPackFolderPreparesAgain(@TempDir Path other) throws Exception {
        Path link = Files.createSymbolicLink(other.resolve("linked"), pack);
        Files.createSymbolicLink(pack.resolve("shaders/broken"), pack.resolve("nowhere"));
        var plain = visit(link, 0, Map.of());
        assertSame(plain, visit(link, 0, Map.of()));
        Files.writeString(pack.resolve("shaders/lib/tint.glsl"), "const float tint = 0.125;\n");
        assertNotEquals(text(plain), text(visit(link, 0, Map.of())));
    }

    @Test
    void aZippedPackIsReusedUntilTheFileChanges(@TempDir Path other) throws Exception {
        Path zip = other.resolve("pack.zip");
        for (String tint : List.of("0.25", "0.0625")) {
            Files.deleteIfExists(zip);
            try (var out = new java.util.zip.ZipOutputStream(Files.newOutputStream(zip))) {
                for (String name : List.of("shaders/lib/tint.glsl", "shaders/world0/final.fsh")) {
                    out.putNextEntry(new java.util.zip.ZipEntry(name));
                    out.write(Files.readString(pack.resolve(name)).replace("0.25", tint).getBytes());
                    out.closeEntry();
                }
            }
            var first = visit(zip, 0, Map.of());
            assertSame(first, visit(zip, 0, Map.of()));
        }
        assertEquals(2, prepared);
    }

    @Test
    void aFailedPreparationIsNotKept() throws Exception {
        assertThrows(IllegalStateException.class, () -> cache.resolve(pack, Map.of(), 0, () -> {
            throw new IllegalStateException("broken shader");
        }));
        visit(0, Map.of());
        assertEquals(1, prepared);
    }
}
