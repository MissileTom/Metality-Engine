package dev.metality.mc263.world;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WetBlockTest {
    @BeforeAll static void start() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test void onlyBlocksThatHoldWaterAreMarked() {
        BlockState stairs = Blocks.OAK_STAIRS.defaultBlockState();
        assertEquals(10080, Mc263ChunkAdapter.markWater(stairs, 10080));
        assertEquals(10080 | 0x8000, Mc263ChunkAdapter.markWater(stairs.setValue(BlockStateProperties.WATERLOGGED, true), 10080));
        assertEquals(10005 | 0x8000, Mc263ChunkAdapter.markWater(Blocks.SEAGRASS.defaultBlockState(), 10005));
        assertEquals(32000, Mc263ChunkAdapter.markWater(Blocks.WATER.defaultBlockState(), 32000));
        assertEquals(10049, Mc263ChunkAdapter.markWater(Blocks.WATER_CAULDRON.defaultBlockState(), 10049));
        assertEquals(10068, Mc263ChunkAdapter.markWater(Blocks.LAVA.defaultBlockState(), 10068));
    }
}
