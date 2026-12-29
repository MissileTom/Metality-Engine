package dev.metality.mc263.shader;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SolidBucketItem;

import java.util.Map;

/** The item number a pack reads while a held item is drawn. Zero means unknown, and the pack then guesses. */
final class IrisHeldItem {
    private IrisHeldItem() {}

    static int id(Item item, Map<String, Integer> items, Map<String, Integer> blocks) {
        if (item instanceof BlockItem block && !(item instanceof SolidBucketItem)) {
            var key = BuiltInRegistries.BLOCK.getKey(block.getBlock());
            Integer id = blocks.get(key.toString());
            return id != null ? id : blocks.getOrDefault(key.getPath(), 0);
        }
        return items.getOrDefault(BuiltInRegistries.ITEM.getKey(item).toString(), -1);
    }

    /**
     * Both hands can share one draw. When they hold different items there is no single right
     * number, so the draw keeps zero. A shield has its own texture and never joins the draw.
     */
    static int forHandDraw(Item main, Item off, Map<String, Integer> items, Map<String, Integer> blocks) {
        if (off == Items.AIR || off == Items.SHIELD || off == main) {
            return main == Items.AIR || main == Items.SHIELD ? 0 : id(main, items, blocks);
        }
        return main == Items.AIR || main == Items.SHIELD ? id(off, items, blocks) : 0;
    }
}
