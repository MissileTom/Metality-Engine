package dev.metality.mc263.shader;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class IrisHeldItemTest {
    private static final Map<String, Integer> ITEMS = Map.of("minecraft:lava_bucket", 44013, "minecraft:compass", 45080);
    private static final Map<String, Integer> BLOCKS = Map.of("minecraft:torch", 10497, "stone", 10080);

    @BeforeAll static void start() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static int draw(Item main, Item off) {
        return IrisHeldItem.forHandDraw(main, off, ITEMS, BLOCKS);
    }

    @Test void aHeldItemBringsItsOwnNumber() {
        assertEquals(44013, draw(Items.LAVA_BUCKET, Items.AIR));
        assertEquals(45080, draw(Items.AIR, Items.COMPASS));
    }

    @Test void aHeldBlockUsesTheBlockNumber() {
        assertEquals(10497, draw(Items.TORCH, Items.AIR));
        assertEquals(10080, draw(Items.STONE, Items.AIR));
        assertEquals(0, draw(Items.DIRT, Items.AIR));
    }

    @Test void anUnlistedItemMatchesNothing() {
        assertEquals(-1, draw(Items.STICK, Items.AIR));
    }

    @Test void twoDifferentItemsStayUnknownButAShieldDoesNotCount() {
        assertEquals(0, draw(Items.LAVA_BUCKET, Items.TORCH));
        assertEquals(10497, draw(Items.TORCH, Items.TORCH));
        assertEquals(44013, draw(Items.LAVA_BUCKET, Items.SHIELD));
        assertEquals(0, draw(Items.AIR, Items.AIR));
    }
}
