package com.artemis.market.web;

import com.artemis.market.ArtemisMarket;
import com.artemis.market.api.events.Action;
import com.artemis.market.api.events.BuyItemEvent;
import com.artemis.market.api.events.SellItemEvent;
import com.artemis.market.api.events.TransactionOutcomeEvent;
import com.artemis.market.managers.ArtemisEconomyHook;
import com.artemis.market.managers.DebtManager;
import com.artemis.market.managers.MarketTxContext;
import com.artemis.market.managers.MoneyManager;
import com.artemis.market.market.MarketManager;
import com.artemis.market.market.unit.Item;
import com.artemis.market.market.unit.Price;
import com.artemis.market.portfolio.Portfolio;
import com.artemis.market.portfolio.PortfoliosManager;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import java.util.UUID;

public final class WebTrading {
    public record Result(boolean ok, String error, double worth, double balance, int holding) {
        static Result fail(String error) { return new Result(false, error, 0, 0, 0); }
    }

    private WebTrading() {}

    public static Result execute(ArtemisMarket plugin, WebSettings s, UUID uuid, String itemId, boolean buy, int amount) throws Exception {
        if (!s.tradingEnabled) return Result.fail("trading_disabled");
        if (amount <= 0 || amount > s.maxTradeAmount) return Result.fail("bad_amount");
        return WebApi.onMain(plugin, () -> {
            Result result = run(s, uuid, itemId, buy, amount);
            Bukkit.getPluginManager().callEvent(new TransactionOutcomeEvent(uuid, itemId,
                    buy ? Action.BUY : Action.SELL, amount, outcome(result), result.worth()));
            return result;
        });
    }

    static TransactionOutcomeEvent.Result outcome(Result result) {
        if (result.ok()) return TransactionOutcomeEvent.Result.COMPLETED;
        return switch (result.error()) {
            case "cancelled" -> TransactionOutcomeEvent.Result.CANCELLED;
            case "top_limit", "bottom_limit" -> TransactionOutcomeEvent.Result.STOCK_LIMIT;
            case "insufficient_funds" -> TransactionOutcomeEvent.Result.FUNDS;
            case "portfolio_full", "not_enough_items" -> TransactionOutcomeEvent.Result.INVENTORY;
            case "market_closed" -> TransactionOutcomeEvent.Result.CLOSED;
            case "debt_locked" -> TransactionOutcomeEvent.Result.DEBT_LOCKED;
            case "must_be_online" -> TransactionOutcomeEvent.Result.OFFLINE;
            case "unknown_item" -> TransactionOutcomeEvent.Result.UNKNOWN_ITEM;
            default -> TransactionOutcomeEvent.Result.PAYMENT_FAILED;
        };
    }

    private static Result run(WebSettings s, UUID uuid, String itemId, boolean buy, int amount) {
        MarketManager market = MarketManager.getInstance();
        if (!market.getActive()) return Result.fail("market_closed");
        Item item = market.getItem(itemId);
        if (item == null) return Result.fail("unknown_item");

        Player online = Bukkit.getPlayer(uuid);
        if (s.tradeRequiresOnline && online == null) return Result.fail("must_be_online");
        OfflinePlayer player = online != null ? online : Bukkit.getOfflinePlayer(uuid);

        Price price = item.getPrice();
        Portfolio portfolio = PortfoliosManager.getInstance().getPortfolio(uuid);
        MoneyManager money = MoneyManager.getInstance();
        boolean limitReached = !price.canStockChange(amount, buy);
        if (limitReached && item.isPriceRestricted()) return Result.fail(buy ? "top_limit" : "bottom_limit");

        double worth;
        if (buy) {
            BuyItemEvent event = new BuyItemEvent(online, item, amount);
            Bukkit.getPluginManager().callEvent(event);
            if (event.isCancelled()) return Result.fail("cancelled");

            worth = ArtemisEconomyHook.roundTwoDecimals(item.buyPrice(amount));
            if (!money.hasEnoughMoney(player, item.getCurrency(), worth)) return Result.fail("insufficient_funds");
            if (!portfolio.hasSpace(item, amount)) return Result.fail("portfolio_full");

            if (!money.withdraw(player, item.getCurrency(), worth, 1 - price.getBuyTaxMultiplier(),
                    MarketTxContext.trade("market-web-buy", item.getIdentifier(), amount))) {
                return Result.fail("transaction_failed");
            }
            item.applyExternalTrade(amount, true, worth, uuid, limitReached, true);
            portfolio.addItem(item, amount);
        } else {
            if (!portfolio.hasItem(item, amount)) return Result.fail("not_enough_items");

            if (DebtManager.getInstance().getDebtOfPlayer(uuid) > 0) return Result.fail("debt_locked");

            SellItemEvent event = new SellItemEvent(online, item, amount);
            Bukkit.getPluginManager().callEvent(event);
            if (event.isCancelled()) return Result.fail("cancelled");

            worth = ArtemisEconomyHook.roundTwoDecimals(item.sellPrice(amount));
            if (!money.deposit(player, item.getCurrency(), worth, price.getSellTaxMultiplier(),
                    MarketTxContext.trade("market-web-sell", item.getIdentifier(), amount))) {
                return Result.fail("transaction_failed");
            }
            item.applyExternalTrade(amount, false, worth, uuid, limitReached, true);
            portfolio.removeItem(item, amount);
        }

        Integer held = portfolio.getContent().get(item);
        return new Result(true, null, worth, money.getBalance(player, item.getCurrency()), held == null ? 0 : held);
    }
}
