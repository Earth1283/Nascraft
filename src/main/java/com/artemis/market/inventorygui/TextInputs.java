package com.artemis.market.inventorygui;

import net.wesjd.anvilgui.AnvilGUI;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.plugin.Plugin;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class TextInputs implements Listener {

    private static final Map<HumanEntity, Inventory> OPEN = new ConcurrentHashMap<>();

    private final Plugin plugin;

    public TextInputs(Plugin plugin) {
        this.plugin = plugin;
    }

    public static void open(Player player, AnvilGUI.Builder input) {
        CursorReturn.toPlayer(player);
        track(player, input.open(player).getInventory());
    }

    static void track(Player player, Inventory input) {
        OPEN.put(player, input);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClose(InventoryCloseEvent event) {
        if (OPEN.remove(event.getPlayer(), event.getInventory())) CursorReturn.toPlayer(event.getPlayer());
    }

    @EventHandler
    public void onDisable(PluginDisableEvent event) {
        if (event.getPlugin().equals(plugin)) OPEN.keySet().forEach(HumanEntity::closeInventory);
    }
}
