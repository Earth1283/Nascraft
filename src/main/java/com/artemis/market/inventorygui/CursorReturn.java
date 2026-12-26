package com.artemis.market.inventorygui;

import org.bukkit.entity.HumanEntity;
import org.bukkit.inventory.ItemStack;

public final class CursorReturn {

    private CursorReturn() {}

    public static void toPlayer(HumanEntity player) {
        ItemStack held = player.getItemOnCursor().clone();
        if (held.isEmpty()) return;
        player.setItemOnCursor(null);
        if (player.isDead()) drop(player, held);
        else for (ItemStack rest : player.getInventory().addItem(held).values()) drop(player, rest);
    }

    private static void drop(HumanEntity player, ItemStack stack) {
        player.getWorld().dropItemNaturally(player.getLocation(), stack);
    }
}
