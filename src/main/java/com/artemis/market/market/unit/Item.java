package com.artemis.market.market.unit;

import com.artemis.market.ArtemisMarket;
import com.artemis.market.advancedgui.Images;
import com.artemis.market.api.events.Action;
import com.artemis.market.api.events.TransactionCompletedEvent;
import com.artemis.market.api.events.TransactionOutcomeEvent;
import com.artemis.market.api.events.TransactionOutcomeEvent.Result;
import com.artemis.market.config.lang.Lang;
import com.artemis.market.config.lang.Message;
import com.artemis.market.crossserver.RedisManager;
import com.artemis.market.database.DatabaseManager;
import com.artemis.market.scheduler.FoliaScheduler;
import com.artemis.market.api.events.BuyItemEvent;
import com.artemis.market.api.events.SellItemEvent;
import com.artemis.market.database.commands.resources.Trade;
import com.artemis.market.discord.DiscordLog;
import com.artemis.market.economy.EconomyEngine;
import com.artemis.market.formatter.Formatter;
import com.artemis.market.formatter.RoundUtils;
import com.artemis.market.managers.InventoryManager;
import com.artemis.market.managers.currencies.CurrenciesManager;
import com.artemis.market.managers.currencies.Currency;
import com.artemis.market.market.MarketManager;
import com.artemis.market.managers.ArtemisEconomyHook;
import com.artemis.market.managers.MarketTxContext;
import com.artemis.market.managers.MoneyManager;
import com.artemis.market.market.resources.Category;
import com.artemis.market.config.Config;
import com.artemis.market.formatter.Style;
import com.artemis.market.market.unit.stats.Instant;
import com.artemis.market.market.unit.stats.ItemStats;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.awt.image.BufferedImage;
import java.time.LocalDateTime;
import java.util.*;

public class Item {

    private ItemStack itemStack;
    private final String identifier;
    private String alias;
    private String taggedAlias;
    private String formattedAlias;
    private final BufferedImage icon;
    private Category category;

    private final Price price;
    private Currency currency;

    private int operations;

    private int volume;

    private float collectedTaxes;

    private ItemStats itemStats;

    private final float multiplier;

    private final Item parent;

    private List<Item> childs = new ArrayList<>();

    boolean restricted;

    public Item (ItemStack itemStack, String identifier, String alias, Category category, BufferedImage image) {

        itemStack.setAmount(1);

        this.itemStack = itemStack;
        this.identifier = identifier;

        setupAlias(alias);

        this.currency = CurrenciesManager.getInstance().getCurrency(
                Config.getInstance().getCurrency(identifier)
        );

        if (currency == null)
            ArtemisMarket.getInstance().getLogger().severe("Item: " + identifier + " doesn't have a valid currency.");

        this.price = new Price(
                this,
                Config.getInstance().getInitialPrice(identifier),
                Config.getInstance().getElasticity(identifier),
                Config.getInstance().getSupport(identifier),
                Config.getInstance().getResistance(identifier),
                Config.getInstance().getNoiseIntensity(identifier));

        this.icon = image;
        this.restricted = Config.getInstance().getRestricted(identifier);

        price.initializeHourValues(DatabaseManager.get().getDatabase().retrieveLastPrice(this));

        this.category = category;
        operations = 0;
        multiplier = 1;
        parent = null;

        itemStats = new ItemStats(this);
    }

    public Item(Item parent, float multiplier, ItemStack itemStack, String identifier, String alias, Currency currency){

        this.currency = parent.getCurrency();

        itemStack.setAmount(1);

        this.parent = parent;
        this.itemStack = itemStack;
        this.multiplier = multiplier;
        this.identifier = identifier;
        this.price = parent.getPrice();
        this.icon = Images.getInstance().getImage(itemStack.getType());

        setupAlias(alias);
    }

    public void setupAlias(String alias) {

        taggedAlias = alias;

        Component miniMessageAlias = MiniMessage.miniMessage().deserialize(alias);

        this.formattedAlias = LegacyComponentSerializer.legacySection().serialize(miniMessageAlias);

        this.alias = extractPlainText(miniMessageAlias);

        if (alias.equals(formattedAlias)) {
            taggedAlias = Lang.get().message(Message.DEFAULT_ITEM_FORMAT).replace("[ALIAS]", alias);
            Component defaultMiniMessageAlias = MiniMessage.miniMessage().deserialize(taggedAlias);
            formattedAlias = LegacyComponentSerializer.legacySection().serialize(defaultMiniMessageAlias);
        }
    }

    public String extractPlainText(Component component) {
        StringBuilder plainText = new StringBuilder();

        if (component instanceof TextComponent) {
            plainText.append(((TextComponent) component).content());
        }

        for (Component child : component.children()) {
            plainText.append(extractPlainText(child));
        }

        return plainText.toString();
    }

    public void addChildItem(Item item) {
        childs.add(item);
    }

    public void removeChildItem(Item item) {
        childs.remove(item);
    }

    public List<Item> getChilds() {
        return childs;
    }

    public String getName() { return alias; }

    public String getTaggedName() { return taggedAlias; }

    public String getFormattedName() { return formattedAlias; }

    public double buyPrice(int amount) {
        return price.getProjectedCost(-amount*multiplier, price.getBuyTaxMultiplier());
    }

    public double sellPrice(int amount) {
        return price.getProjectedCost(amount*multiplier, price.getSellTaxMultiplier());
    }

    private double outcome(UUID uuid, Action action, int amount, Result result, double value) {
        Bukkit.getPluginManager().callEvent(new TransactionOutcomeEvent(uuid, getIdentifier(), action, amount,
                result, result == Result.COMPLETED ? value : 0));
        return value;
    }

    public double buy(int amount, UUID uuid, boolean feedback) {

        Player player = Bukkit.getPlayer(uuid);
        OfflinePlayer offlinePlayer = Bukkit.getOfflinePlayer(uuid);

        boolean limitReached = !price.canStockChange(amount, true);

        if (limitReached && restricted) {
            if (player != null && feedback) Lang.get().message(player, Message.TOP_LIMIT_REACHED);
            return outcome(uuid, Action.BUY, amount, Result.STOCK_LIMIT, 0);
        }

        BuyItemEvent event = new BuyItemEvent(player, this, amount);
        Bukkit.getPluginManager().callEvent(event);

        if (event.isCancelled()) return outcome(uuid, Action.BUY, amount, Result.CANCELLED, 0);

        if (!MarketManager.getInstance().getActive()) {
            if (player != null && feedback) Lang.get().message(player, Message.SHOP_CLOSED);
            return outcome(uuid, Action.BUY, amount, Result.CLOSED, 0);
        }

        double worth = ArtemisEconomyHook.roundTwoDecimals(price.getProjectedCost(-amount*multiplier, price.getBuyTaxMultiplier()));

        if (!checkBalance(offlinePlayer, player, feedback, worth)) return outcome(uuid, Action.BUY, amount, Result.FUNDS, 0);
        if (!InventoryManager.checkInventory(player, feedback, itemStack, amount)) return outcome(uuid, Action.BUY, amount, Result.INVENTORY, 0);

        if (!MoneyManager.getInstance().withdraw(
                offlinePlayer, currency, worth, (1 - price.getBuyTaxMultiplier()),
                MarketTxContext.trade("market-buy", getIdentifier(), amount))) {
            if (player != null && feedback) Lang.get().message(player, currency.getNotEnoughMessage());
            return outcome(uuid, Action.BUY, amount, Result.PAYMENT_FAILED, 0);
        }

        if (player != null && feedback) {
            InventoryManager.addItemsToInventory(player, itemStack, amount);
        }

        if (player != null && feedback) Lang.get().message(player, Message.BUY_MESSAGE, Formatter.format(currency, worth, Style.ROUND_BASIC), String.valueOf(amount), taggedAlias);

        double tax = Math.max(0.0, price.getValue() * (price.getBuyTaxMultiplier() - 1) * amount * multiplier);
        if (!limitReached) {
            if (parent != null)
                parent.updateInternalValues(amount,
                        amount*price.getValue(),
                        -amount*multiplier,
                        tax);
            else
                updateInternalValues(amount,
                        amount*price.getValue(),
                        -amount*multiplier,
                        tax);
        }

        EconomyEngine.recordTrade(this, true, worth, limitReached ? 0 : -amount*multiplier);

        Trade trade = new Trade(this, LocalDateTime.now(), worth, amount, true, false, uuid);

        DatabaseManager.get().getDatabase().saveTrade(trade);

        if (Config.getInstance().getDiscordEnabled() && Config.getInstance().getLogChannelEnabled())
            DiscordLog.getInstance().sendTradeLog(trade);

        MarketManager.getInstance().addOperation();

        TransactionCompletedEvent transactionEvent = new TransactionCompletedEvent(uuid, player, this, amount, Action.BUY, worth, tax, true);
        Bukkit.getPluginManager().callEvent(transactionEvent);

        return outcome(uuid, Action.BUY, amount, Result.COMPLETED, worth);
    }

    public double buyWithoutCost(int amount, UUID uuid) {

        Player player = Bukkit.getPlayer(uuid);

        boolean limitReached = !price.canStockChange(amount, true);

        if (limitReached && restricted) {
            return 0;
        }

        BuyItemEvent event = new BuyItemEvent(player, this, amount);
        Bukkit.getPluginManager().callEvent(event);

        if (event.isCancelled()) return 0;

        if(!MarketManager.getInstance().getActive()) { Lang.get().message(player, Message.SHOP_CLOSED); return 0; }

        double worth = price.getProjectedCost(-amount*multiplier, price.getBuyTaxMultiplier());
        double tax = Math.max(0.0, price.getValue() * (price.getBuyTaxMultiplier() - 1) * amount * multiplier);

        if (!limitReached) {
            if (parent != null)
                parent.updateInternalValues(amount,
                        amount*price.getValue(),
                        -amount*multiplier,
                        tax);
            else
                updateInternalValues(amount,
                        amount*price.getValue(),
                        -amount*multiplier,
                        tax);
        }

        EconomyEngine.recordTrade(this, true, worth, limitReached ? 0 : -amount*multiplier);

        Trade trade = new Trade(this, LocalDateTime.now(), worth, amount, true, false, uuid);

        DatabaseManager.get().getDatabase().saveTrade(trade);

        if (Config.getInstance().getDiscordEnabled() && Config.getInstance().getLogChannelEnabled())
            DiscordLog.getInstance().sendTradeLog(trade);

        MarketManager.getInstance().addOperation();

        TransactionCompletedEvent transactionEvent = new TransactionCompletedEvent(uuid, player, this, amount, Action.BUY, worth, tax);
        Bukkit.getPluginManager().callEvent(transactionEvent);

        return worth;
    }

    public boolean checkBalance(OfflinePlayer offlinePlayer, Player player, boolean feedback, double money) {
        if (!MoneyManager.getInstance().hasEnoughMoney(offlinePlayer, currency, money)) {
            if (player != null && feedback) Lang.get().message(player, currency.getNotEnoughMessage());
            return false;
        }
        return true;
    }

    public double sell(int amount, UUID uuid, boolean feedback) {

        Player player = Bukkit.getPlayer(uuid);
        OfflinePlayer offlinePlayer = Bukkit.getOfflinePlayer(uuid);

        boolean limitReached = !price.canStockChange(amount, false);

        if (limitReached && restricted) {
            if (player != null && feedback) Lang.get().message(player, Message.BOTTOM_LIMIT_REACHED);
            return outcome(uuid, Action.SELL, amount, Result.STOCK_LIMIT, -1);
        }

        SellItemEvent event = new SellItemEvent(player, this, amount);
        Bukkit.getPluginManager().callEvent(event);

        if (event.isCancelled()) return outcome(uuid, Action.SELL, amount, Result.CANCELLED, -1);

        if (!MarketManager.getInstance().getActive()) {
            if (player != null && feedback) Lang.get().message(player, Message.SHOP_CLOSED);
            return outcome(uuid, Action.SELL, amount, Result.CLOSED, -1);
        }

        ItemStack operationItemStack = itemStack.clone();

        operationItemStack.setAmount(1);

        if (player != null && feedback && !InventoryManager.containsAtLeast(player, operationItemStack, amount)) {
            Lang.get().message(player, Message.NOT_ENOUGH_ITEMS);
            return outcome(uuid, Action.SELL, amount, Result.INVENTORY, -1);
        }

        double worth = ArtemisEconomyHook.roundTwoDecimals(price.getProjectedCost(amount*multiplier, price.getSellTaxMultiplier()));

        if (player != null && feedback) {
            InventoryManager.removeItems(player, operationItemStack, amount);
        }

        if (!MoneyManager.getInstance().deposit(
                offlinePlayer, currency, worth, price.getSellTaxMultiplier(),
                MarketTxContext.trade("market-sell", getIdentifier(), amount))) {
            if (player != null && feedback) {
                InventoryManager.addItemsToInventory(player, operationItemStack, amount);
            }
            return outcome(uuid, Action.SELL, amount, Result.PAYMENT_FAILED, -1);
        }

        double tax = Math.max(0.0, price.getValue() * (1 - price.getSellTaxMultiplier()) * amount * multiplier);
        if (!limitReached) {
            if (parent != null)
                parent.updateInternalValues(amount,
                        amount*price.getValue(),
                        amount*multiplier,
                        tax);
            else
                updateInternalValues(amount,
                        amount*price.getValue(),
                        amount*multiplier,
                        tax);
        }

        double settledWorth = worth;
        worth = RoundUtils.round(worth);

        if (player != null && feedback) Lang.get().message(player, Message.SELL_MESSAGE, Formatter.format(currency, worth, Style.ROUND_BASIC), String.valueOf(amount), taggedAlias);

        EconomyEngine.recordTrade(this, false, worth, limitReached ? 0 : amount*multiplier);

        Trade trade = new Trade(this, LocalDateTime.now(), worth, amount, false, false, uuid);

        DatabaseManager.get().getDatabase().saveTrade(trade);
        if (Config.getInstance().getDiscordEnabled() && Config.getInstance().getLogChannelEnabled())
            DiscordLog.getInstance().sendTradeLog(trade);
        MarketManager.getInstance().addOperation();

        TransactionCompletedEvent transactionEvent = new TransactionCompletedEvent(uuid, player, this, amount, Action.SELL, settledWorth, tax, true);
        Bukkit.getPluginManager().callEvent(transactionEvent);

        outcome(uuid, Action.SELL, amount, Result.COMPLETED, settledWorth);
        return worth;
    }

    public double sellWithoutPayment(int amount, UUID uuid) {

        Player player = Bukkit.getPlayer(uuid);

        boolean limitReached = !price.canStockChange(amount, false);

        if (limitReached && restricted) {
            return -1;
        }

        SellItemEvent event = new SellItemEvent(player, this, amount);
        Bukkit.getPluginManager().callEvent(event);

        if (event.isCancelled()) return -1;

        if (!MarketManager.getInstance().getActive()) {
            return -1;
        }

        ItemStack operationItemStack = itemStack.clone();

        operationItemStack.setAmount(1);

        double worth = price.getProjectedCost(amount*multiplier, price.getSellTaxMultiplier());
        double tax = Math.max(0.0, price.getValue() * (1 - price.getSellTaxMultiplier()) * amount * multiplier);

        if (!limitReached) {
            if (parent != null)
                parent.updateInternalValues(amount,
                        amount*price.getValue(),
                        amount*multiplier,
                        tax);
            else
                updateInternalValues(amount,
                        amount*price.getValue(),
                        amount*multiplier,
                        tax);
        }

        worth = RoundUtils.round(worth);

        EconomyEngine.recordTrade(this, false, worth, limitReached ? 0 : amount*multiplier);

        Trade trade = new Trade(this, LocalDateTime.now(), worth, amount, false, false, uuid);

        DatabaseManager.get().getDatabase().saveTrade(trade);
        if (Config.getInstance().getDiscordEnabled() && Config.getInstance().getLogChannelEnabled())
            DiscordLog.getInstance().sendTradeLog(trade);
        MarketManager.getInstance().addOperation();

        TransactionCompletedEvent transactionEvent = new TransactionCompletedEvent(uuid, player, this, amount, Action.SELL, worth, tax);
        Bukkit.getPluginManager().callEvent(transactionEvent);

        return worth;
    }

    public void applyExternalTrade(int amount, boolean buy, double worth, UUID uuid, boolean limitReached) {
        applyExternalTrade(amount, buy, worth, uuid, limitReached, false);
    }

    public void applyExternalTrade(int amount, boolean buy, double worth, UUID uuid, boolean limitReached, boolean settled) {
        float stockChange = buy ? -amount * multiplier : amount * multiplier;
        double tax = Math.max(0.0, buy
                ? price.getValue() * (price.getBuyTaxMultiplier() - 1) * amount * multiplier
                : price.getValue() * (1 - price.getSellTaxMultiplier()) * amount * multiplier);
        if (!limitReached) {
            Item target = parent != null ? parent : this;
            target.updateInternalValues(amount, amount * price.getValue(), stockChange, tax);
        }

        EconomyEngine.recordTrade(this, buy, worth, limitReached ? 0 : stockChange);

        Trade trade = new Trade(this, LocalDateTime.now(), worth, amount, buy, false, uuid);
        DatabaseManager.get().getDatabase().saveTrade(trade);
        if (Config.getInstance().getDiscordEnabled() && Config.getInstance().getLogChannelEnabled())
            DiscordLog.getInstance().sendTradeLog(trade);
        MarketManager.getInstance().addOperation();

        Bukkit.getPluginManager().callEvent(new TransactionCompletedEvent(uuid, Bukkit.getPlayer(uuid), this, amount,
                buy ? Action.BUY : Action.SELL, worth, tax, settled));
    }

    public List<Double> getValuesPastHour() {
        return price.getValuesPastHour();
    }

    public void ghostBuyItem(int amount) {
        EconomyEngine.recordTrade(this, true, amount*price.getValue()*price.getBuyTaxMultiplier(), -amount);
        updateInternalValues(amount, amount*price.getValue(), -amount, price.getValue()*(price.getBuyTaxMultiplier()-1)*amount);
        MarketManager.getInstance().addOperation();
    }

    public void ghostSellItem(int amount) {
        EconomyEngine.recordTrade(this, false, amount*price.getValue()*price.getSellTaxMultiplier(), amount);
        updateInternalValues(amount, amount*price.getValue(), amount, price.getValue()*(1-price.getSellTaxMultiplier())*amount);
        MarketManager.getInstance().addOperation();
    }

    private void updateInternalValues(int operations, double volume, float stockChange, double taxes) {
        this.operations += operations;
        this.volume += volume;
        this.price.changeStock(stockChange);
        this.collectedTaxes += taxes;
        publishStateIfNetworked();
    }

    private void publishStateIfNetworked() {
        ArtemisMarket plugin = ArtemisMarket.getInstance();
        if (plugin == null) return;
        RedisManager redis = plugin.getRedisManager();
        if (redis == null || !redis.isConnected()) return;

        long gv = redis.nextGlobalVersion(identifier);
        if (gv <= 0) return;
        price.setVersion(gv);
        double stock = price.getStock();
        FoliaScheduler.runAsync(plugin, () -> redis.publishAssetUpdate(identifier, stock, gv));
    }

    public String getIdentifier() { return identifier; }

    public List<Material> getParentAndChildsMaterials() {
        List<Material> materials = new ArrayList<>();

        materials.add(itemStack.getType());

        for (Item item : childs)
            materials.add(item.getItemStack().getType());

        return materials;
    }

    public boolean isParent() { return parent == null; }

    public Item getParent() { return parent; }

    public float getMultiplier() { return multiplier; }

    public Price getPrice() { return price; }

    public Currency getCurrency() { return currency; }

    public void setCurrency(Currency currency) { this.currency = currency; }

    public int getOperations() { return operations; }

    public void lowerOperations() {
        if (operations > 10) {
            operations -= Math.round((float) operations/60f);
            operations -= 3;
        } else if (operations > 1){
            operations -= 1;
        }
    }

    public int getVolume() { return volume; }

    public float getCollectedTaxes() { return collectedTaxes; }

    public void setCollectedTaxes(float newCollectedTaxes) { collectedTaxes = newCollectedTaxes; }

    public void addVolume(int volume) { this.volume += volume; }

    public void restartVolume() { volume = 0; }

    public ItemStats getItemStats() { return itemStats; }

    public Category getCategory() { return category; }

    public void setCategory(Category category) { this.category = category; }

    public void changeProperties(double initialPrice, String alias, float elasticity, float noiseSensibility, double support, double resistance) {

        price.setInitialValue(initialPrice)
                .setElasticity(elasticity)
                .setNoiseIntensity(noiseSensibility)
                .setSupport(support)
                .setResistance(resistance);

        this.alias = alias;
    }

    public ItemStack getItemStack() { return itemStack.clone(); }

    public ItemStack peekItemStack() { return itemStack; }

    public ItemStack getItemStack(int quantity) {
        ItemStack clonedItemStack = itemStack.clone();
        clonedItemStack.setAmount(quantity);
        return clonedItemStack;
    }

    public void setItemStack(ItemStack itemStack) {
        this.itemStack = itemStack;
        MarketManager.getInstance().invalidateLookups();
    }

    public BufferedImage getIcon() { return icon; }

    public boolean isPriceRestricted() { return restricted; }

    public double getChangeLastDay() {
        Instant firstInstant = DatabaseManager.get().getDatabase().getDayPrices(this).get(0);

        double firstValue = firstInstant.getPrice();

        if (firstValue == 0) return 0;

        return ((price.getValue() - firstInstant.getPrice()) / firstInstant.getPrice());
    }

}
