package com.artemis.market.api.events;

import com.artemis.market.market.unit.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import java.util.UUID;

public class TransactionCompletedEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID playerUuid;
    private final Player player;
    private final Item item;
    private final float amount;
    private final double price;
    private final double tax;
    private final Action action;
    private final boolean settled;
    public boolean isSettled() { return settled; }

    public TransactionCompletedEvent(Player player, Item item, float amount, Action action, double price) {
        this(player != null ? player.getUniqueId() : null, player, item, amount, action, price, 0.0);
    }

    public TransactionCompletedEvent(UUID playerUuid, Player player, Item item, float amount, Action action, double price) {
        this(playerUuid, player, item, amount, action, price, 0.0);
    }

    public TransactionCompletedEvent(UUID playerUuid, Player player, Item item, float amount, Action action, double price, double tax) {
        this(playerUuid, player, item, amount, action, price, tax, false);
    }

    public TransactionCompletedEvent(UUID playerUuid, Player player, Item item, float amount, Action action, double price,
                                     double tax, boolean settled) {
        this.settled = settled;
        this.playerUuid = playerUuid != null ? playerUuid : (player != null ? player.getUniqueId() : null);
        this.player = player;
        this.item = item;
        this.amount = amount;
        this.action = action;
        this.price = price;
        this.tax = tax;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }

    public UUID getPlayerUuid() {
        return playerUuid;
    }

    public Player getPlayer() {
        return player;
    }

    public Item getItem() {
        return item;
    }

    public float getAmount() {
        return amount;
    }

    public Action getAction() {
        return action;
    }

    public double getPrice() { return price; }

    public double getTax() { return tax; }

}
