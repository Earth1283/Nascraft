package com.artemis.market.inventorygui;

import com.artemis.market.scheduler.FoliaScheduler;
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

    private record Input(Inventory inventory, Runnable onCancel) {}

    private static final Map<HumanEntity, Input> OPEN = new ConcurrentHashMap<>();

    private final Plugin plugin;

    public TextInputs(Plugin plugin) {
        this.plugin = plugin;
    }

    public static void open(Player player, AnvilGUI.Builder input) {
        open(player, input, () -> {});
    }

    public static void open(Player player, AnvilGUI.Builder input, Runnable onCancel) {
        CursorReturn.toPlayer(player);
        track(player, input.open(player).getInventory(), onCancel);
    }

    static void track(Player player, Inventory inventory, Runnable onCancel) {
        OPEN.put(player, new Input(inventory, onCancel));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClose(InventoryCloseEvent event) {
        HumanEntity player = event.getPlayer();
        Input input = OPEN.get(player);
        if (input == null || !event.getInventory().equals(input.inventory())) return;
        OPEN.remove(player);
        CursorReturn.toPlayer(player);
        if (event.getReason() != InventoryCloseEvent.Reason.PLAYER) return;
        FoliaScheduler.runAtEntityLater(plugin, player, () -> {
            if (player.isValid()) input.onCancel().run();
        }, 1L);
    }

    @EventHandler
    public void onDisable(PluginDisableEvent event) {
        if (event.getPlugin().equals(plugin)) OPEN.keySet().forEach(HumanEntity::closeInventory);
    }
}
