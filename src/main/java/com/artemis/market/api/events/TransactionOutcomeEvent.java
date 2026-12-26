package com.artemis.market.api.events;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import java.util.UUID;

public final class TransactionOutcomeEvent extends Event {

    public enum Result { COMPLETED, CANCELLED, STOCK_LIMIT, CLOSED, FUNDS, INVENTORY, PAYMENT_FAILED, DEBT_LOCKED, OFFLINE, UNKNOWN_ITEM }
    private static final HandlerList HANDLERS = new HandlerList();
    private final UUID playerUuid;
    private final String itemId;
    private final Action action;
    private final int quantity;
    private final Result result;
    private final double settledAmount;

    public TransactionOutcomeEvent(UUID playerUuid, String itemId, Action action, int quantity,
                                   Result result, double settledAmount) {
        this.playerUuid = playerUuid;
        this.itemId = itemId;
        this.action = action;
        this.quantity = quantity;
        this.result = result;
        this.settledAmount = settledAmount;
    }

    public UUID getPlayerUuid() { return playerUuid; }
    public String getItemId() { return itemId; }
    public Action getAction() { return action; }
    public int getQuantity() { return quantity; }
    public Result getResult() { return result; }
    public double getSettledAmount() { return settledAmount; }
    public static HandlerList getHandlerList() { return HANDLERS; }
    @Override public HandlerList getHandlers() { return HANDLERS; }
}
