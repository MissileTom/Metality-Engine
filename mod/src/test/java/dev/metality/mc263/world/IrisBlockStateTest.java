package dev.metality.mc263.world;

import dev.metality.shader.legacy.IrisPropertiesAndOptionParser;
import dev.metality.shader.legacy.ShaderPackArchive;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class IrisBlockStateTest {
    @BeforeAll static void start() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test void glowBerriesLitLampsAndPlantTopsGetTheirOwnNumber(@TempDir Path dir) throws Exception {
        Files.writeString(Files.createDirectories(dir.resolve("shaders")).resolve("block.properties"), """
                block.10629 = cave_vines:berries=false
                block.10632 = cave_vines:berries=true
                block.10005 = tall_grass:half=lower
                block.10021 = tall_grass:half=upper
                block.10440 = redstone_lamp:lit=false
                block.10444 = redstone_lamp:lit=true
                block.10565 = sea_pickle:waterlogged=false
                block.10566 = sea_pickle:waterlogged=true
                block.40000 = dirt
                """);
        try (var archive = ShaderPackArchive.open(dir)) {
            var rules = IrisPropertiesAndOptionParser.parse(archive, Map.of()).packConfig().blockRules();
            var vine = Blocks.CAVE_VINES.defaultBlockState();
            assertEquals(10629, Mc263ChunkAdapter.irisId(vine, rules));
            assertEquals(10632, Mc263ChunkAdapter.irisId(vine.setValue(BlockStateProperties.BERRIES, true), rules));
            var grass = Blocks.TALL_GRASS.defaultBlockState();
            assertEquals(10005, Mc263ChunkAdapter.irisId(grass, rules));
            assertEquals(10021, Mc263ChunkAdapter.irisId(grass.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER), rules));
            var lamp = Blocks.REDSTONE_LAMP.defaultBlockState();
            assertEquals(10440, Mc263ChunkAdapter.irisId(lamp, rules));
            assertEquals(10444, Mc263ChunkAdapter.irisId(lamp.setValue(BlockStateProperties.LIT, true), rules));
            var pickle = Blocks.SEA_PICKLE.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, false);
            var wet = pickle.setValue(BlockStateProperties.WATERLOGGED, true);
            assertEquals(10565, Mc263ChunkAdapter.lookupIrisIdFast(pickle, new int[0], rules));
            assertEquals(10566 | 0x8000, Mc263ChunkAdapter.lookupIrisIdFast(wet, new int[0], rules), "its own number and the water mark");
            assertEquals(0, Mc263ChunkAdapter.irisId(Blocks.STONE.defaultBlockState(), rules));
            assertEquals(0, Mc263ChunkAdapter.irisId(Blocks.DIRT.defaultBlockState(), rules), "a number must not touch the water mark");
        }
    }
}
