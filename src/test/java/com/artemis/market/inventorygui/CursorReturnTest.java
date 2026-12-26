package com.artemis.market.inventorygui;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class CursorReturnTest {

    private final Plugin market = mock(Plugin.class);
    private final TextInputs inputs = new TextInputs(market);
    private final Player player = mock(Player.class);
    private final PlayerInventory storage = mock(PlayerInventory.class);
    private final World world = mock(World.class);
    private final Inventory input = mock(Inventory.class);
    private final ItemStack held = mock(ItemStack.class);
    private final ItemStack nothing = mock(ItemStack.class);

    @BeforeEach
    void playerHoldsAStack() {
        when(held.clone()).thenReturn(held);
        when(nothing.clone()).thenReturn(nothing);
        when(nothing.isEmpty()).thenReturn(true);
        when(player.getItemOnCursor()).thenReturn(held);
        doAnswer(call -> when(player.getItemOnCursor()).thenReturn(nothing)).when(player).setItemOnCursor(null);
        when(player.getInventory()).thenReturn(storage);
        when(player.getWorld()).thenReturn(world);
        when(storage.addItem(held)).thenReturn(new HashMap<>());
    }

    private void close(Inventory inventory) {
        InventoryView view = mock(InventoryView.class);
        when(view.getPlayer()).thenReturn(player);
        when(view.getTopInventory()).thenReturn(inventory);
        inputs.onClose(new InventoryCloseEvent(view));
    }

    private static PluginDisableEvent disabling(Plugin plugin) {
        PluginDisableEvent event = mock(PluginDisableEvent.class);
        when(event.getPlugin()).thenReturn(plugin);
        return event;
    }

    @Test
    void closingATextInputReturnsTheStackOnce() {
        TextInputs.track(player, input);
        close(input);
        close(input);
        verify(storage, times(1)).addItem(held);
        verify(world, never()).dropItemNaturally(any(), any());
    }

    @Test
    void otherWindowsAreLeftAlone() {
        TextInputs.track(player, input);
        close(mock(Inventory.class));
        verify(player, never()).setItemOnCursor(any());
        close(input);
    }

    @Test
    void untrackedPlayersAreLeftAlone() {
        close(input);
        verify(player, never()).setItemOnCursor(any());
    }

    @Test
    void whatDoesNotFitIsDropped() {
        ItemStack rest = mock(ItemStack.class);
        when(storage.addItem(held)).thenReturn(new HashMap<>(Map.of(0, rest)));
        CursorReturn.toPlayer(player);
        verify(world).dropItemNaturally(any(), same(rest));
    }

    @Test
    void deadPlayersDropTheStack() {
        when(player.isDead()).thenReturn(true);
        when(player.getLocation()).thenReturn(mock(Location.class));
        CursorReturn.toPlayer(player);
        verify(world).dropItemNaturally(any(), same(held));
        verify(storage, never()).addItem(any());
    }

    @Test
    void stoppingTheMarketClosesOpenTextInputs() {
        doAnswer(call -> { close(input); return null; }).when(player).closeInventory();
        TextInputs.track(player, input);
        inputs.onDisable(disabling(mock(Plugin.class)));
        verify(player, never()).closeInventory();
        inputs.onDisable(disabling(market));
        verify(storage).addItem(held);
    }
}
