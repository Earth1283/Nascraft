package com.artemis.market;

import com.artemis.market.advancedgui.LayoutModifier;
import com.artemis.market.api.ArtemisMarketAPI;
import com.artemis.market.chart.price.ItemChartReduced;
import com.artemis.market.commands.admin.artemismarket.ArtemisMarketCommand;
import com.artemis.market.commands.admin.artemismarket.ArtemisMarketLogListener;
import com.artemis.market.commands.admin.marketeditor.edit.item.EditItemMenuListener;
import com.artemis.market.commands.admin.marketeditor.edit.category.CategoryEditorListener;
import com.artemis.market.commands.admin.marketeditor.overview.MarketEditorInvListener;
import com.artemis.market.commands.alert.AlertsCommand;
import com.artemis.market.commands.alert.SetAlertCommand;
import com.artemis.market.commands.discord.DiscordCommand;
import com.artemis.market.commands.portfolio.PortfolioCommand;
import com.artemis.market.commands.economy.EconomyCommand;
import com.artemis.market.economy.EconomyEngine;
import com.artemis.market.commands.web.WebCodeCommand;
import com.artemis.market.web.WebServer;
import com.artemis.market.crossserver.RedisManager;
import com.artemis.market.database.Database;
import com.artemis.market.database.BaseDatabase;
import com.artemis.market.database.ItemState;
import com.artemis.market.database.mysql.MySQL;
import com.artemis.market.images.ItemTextureProvider;
import com.artemis.market.inventorygui.Portfolio.PortfolioInventory;
import com.artemis.market.commands.market.MarketCommand;
import com.artemis.market.commands.sell.SellHandCommand;
import com.artemis.market.commands.sell.SellAllCommand;
import com.artemis.market.commands.sell.sellinv.SellInvListener;
import com.artemis.market.commands.sell.sellinv.SellInvCommand;
import com.artemis.market.commands.sellwand.GiveSellWandCommand;
import com.artemis.market.database.DatabaseManager;
import com.artemis.market.discord.DiscordBot;
import com.artemis.market.commands.discord.LinkCommand;
import com.artemis.market.discord.linking.LinkingMethod;
import com.artemis.market.inventorygui.InventoryListener;
import com.artemis.market.inventorygui.TextInputs;
import com.artemis.market.managers.EventsManager;
import com.artemis.market.placeholderapi.PAPIExpansion;
import com.artemis.market.scheduler.FoliaScheduler;
import com.artemis.market.config.Config;
import com.artemis.market.sellwand.WandListener;
import com.artemis.market.updatechecker.UpdateChecker;
import me.leoko.advancedgui.AdvancedGUI;
import me.leoko.advancedgui.manager.GuiItemManager;
import me.leoko.advancedgui.manager.GuiWallManager;
import me.leoko.advancedgui.manager.LayoutManager;
import me.leoko.advancedgui.utils.VersionMediator;
import net.milkbowl.vault.permission.Permission;
import org.apache.commons.io.FileUtils;
import org.bstats.bukkit.Metrics;
import org.bstats.charts.AdvancedPie;
import org.bstats.charts.SimplePie;
import org.bstats.charts.SingleLineChart;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import net.milkbowl.vault.economy.Economy;

import java.io.*;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Callable;

public class ArtemisMarket extends JavaPlugin {

    private static ArtemisMarket main;
    private static ArtemisMarketAPI apiInstance;
    private static Economy economy = null;
    private static Permission perms = null;

    private RedisManager redisManager;

    private static final String AGUI_VERSION = "2.2.8";

    public static ArtemisMarket getInstance() { return main; }

    public static ArtemisMarketAPI getAPI() { return apiInstance == null ? apiInstance = new ArtemisMarketAPI() : apiInstance; }

    public RedisManager getRedisManager() { return redisManager; }

    @Override
    public void onEnable() {

        main = this;

        Config config = Config.getInstance();

        ItemTextureProvider.init(this);

        if (!setupEconomy())
            getLogger().warning("Neither ArtemisEconomy nor Vault is installed! You'll have to provide another supplier.");

        setupPermissions();

        Plugin AGUI = Bukkit.getPluginManager().getPlugin("AdvancedGUI");

        if (AGUI == null || !AGUI.isEnabled()) {
            getLogger().warning("AdvancedGUI is not installed! You won't have graphs in-game without it!");
            getLogger().warning("Learn more about AdvancedGUI here: https://www.spigotmc.org/resources/83636/");
        } else {
            if (config.getCheckResources()) checkResources();
            LayoutModifier.getInstance();
            if (!Bukkit.getPluginManager().getPlugin("AdvancedGUI").getDescription().getVersion().equals(AGUI_VERSION))
                getLogger().warning("This plugin was made using AdvancedGUI " + AGUI_VERSION + "! You may encounter errors on other versions");
        }

        if (Bukkit.getPluginManager().getPlugin("PlaceholderAPI") != null) {
            getLogger().info("PlaceholderAPI detected!");
            new PAPIExpansion().register();
        }

        if (config.getDiscordEnabled()) {
            getLogger().info("Enabling discord extension...");

            if (Config.getInstance().getLinkingMethod().equals(LinkingMethod.NATIVE)
            && config.isCommandEnabled("link")) new LinkCommand();
            if (Config.getInstance().getOptionAlertEnabled()) {
                if (config.isCommandEnabled("alerts")) new AlertsCommand();
                if (config.isCommandEnabled("setalerts")) new SetAlertCommand();
            }
            if (config.isCommandEnabled("discord")) new DiscordCommand();

            new DiscordBot();
            getLogger().info("Discord extension loaded!");
        }

        if (config.getSellWandsEnabled()) {
            if (config.isCommandEnabled("givesellwand")) new GiveSellWandCommand();
            Bukkit.getPluginManager().registerEvents(new WandListener(), this);
            Services.get().wands();
        }

        if (config.getLoansEnabled()) {
            Services.get().debt();
        }

        createImagesFolder();

        Services.get().market();

        EconomyEngine.start(this);

        if (config.isCrossServerEnabled()) {
            if (!(DatabaseManager.get().getDatabase() instanceof MySQL))
                getLogger().warning("cross-server.enabled is true but database.type is not MySQL — "
                        + "servers cannot share one market over SQLite. Set database.type: MySQL.");

            redisManager = new RedisManager(this, config.getNodeId());
            try {
                redisManager.connect();
                for (var item : Services.get().market().getAllParentItems())
                    redisManager.seedVersionIfNeeded(item.getIdentifier(), item.getPrice().getVersion());
            } catch (Exception e) {
                getLogger().warning("Redis unavailable — cross-server sync disabled: " + e.getMessage());
                redisManager = null;
            }

            // Re-pull persisted state periodically to recover any
            // updates missed over pub/sub
            if (redisManager != null) {
                long reconcileTicks = 20L * 60L * 5L; // every 5 minutes
                FoliaScheduler.runAsyncTimer(this, this::reconcileMarketFromDatabase, reconcileTicks, reconcileTicks);
            }
        }

        if (config.isCommandEnabled("artemismarket")) {
            new ArtemisMarketCommand();

            Bukkit.getPluginManager().registerEvents(new ArtemisMarketLogListener(), this);

            Bukkit.getPluginManager().registerEvents(new MarketEditorInvListener(), this);
            Bukkit.getPluginManager().registerEvents(new EditItemMenuListener(), this);
            Bukkit.getPluginManager().registerEvents(new CategoryEditorListener(), this);
        }

        if (config.isCommandEnabled("market")) {
            new MarketCommand();
            Bukkit.getPluginManager().registerEvents(new InventoryListener(), this);
        }

        if (config.isCommandEnabled("sellhand")) new SellHandCommand();

        if (config.isCommandEnabled("economy")) new EconomyCommand();

        if (com.artemis.market.managers.ArtemisNationsHook.init(getServer())) {
            getLogger().info("Hooked into ArtemisNations.");
            com.artemis.market.managers.ArtemisNationsHook.get().registerRaidShockListener(this);
        }

        WebServer.start(this);
        if (WebServer.get() != null && config.isCommandEnabled("webcode"))
            new WebCodeCommand(WebServer.get().settings().loginCommand);

        if (config.isCommandEnabled("sell-menu")) {
            new SellInvCommand();
            Bukkit.getPluginManager().registerEvents(new SellInvListener(), this);
        }

        if (config.isCommandEnabled("sellall")) new SellAllCommand();

        if (config.isCommandEnabled("portfolio")) {
            new PortfolioCommand();
            Bukkit.getPluginManager().registerEvents(new PortfolioInventory(), this);
        }

        Bukkit.getPluginManager().registerEvents(new EventsManager(), this);
        Bukkit.getPluginManager().registerEvents(new TextInputs(this), this);
        ItemChartReduced.load();

        long purgeTicks = 20L * 60L * 60L * 6L;
        FoliaScheduler.runAsyncTimer(this, () -> {
            if (!Config.getInstance().isPrimaryNode()) return;
            Database db = DatabaseManager.get().getDatabase();
            if (db instanceof BaseDatabase) {
                ((BaseDatabase) db).purgeOldData();
            } else {
                db.purgeHistory();
                db.purgeAlerts();
            }
        }, purgeTicks, purgeTicks);
    }

    @Override
    public void onDisable() {

        WebServer web = WebServer.get();
        if (web != null) web.stop();

        EconomyEngine engine = EconomyEngine.get();
        if (engine != null) engine.shutdown();

        if (redisManager != null) redisManager.disconnect();

        getLogger().info("Saving and closing connection with database...");
        DatabaseManager.get().getDatabase().disconnect();
        getLogger().info("Done!");

        if (Config.getInstance().getDiscordEnabled() && DiscordBot.getInstance() != null) {
            DiscordBot.getInstance().sendClosedMessage();
            DiscordBot.getInstance().getJDA().shutdown();
        }

        ItemTextureProvider.close();
    }

    private void reconcileMarketFromDatabase() {
        Database db = DatabaseManager.get().getDatabase();
        if (!(db instanceof BaseDatabase bd)) return;

        Map<String, ItemState> states = bd.loadItemStates();
        FoliaScheduler.runGlobal(this, () -> {
            int applied = 0;
            for (var entry : states.entrySet()) {
                var item = Services.get().market().getItem(entry.getKey());
                if (item == null || !item.isParent()) continue;
                if (item.getPrice().applyRemoteState(entry.getValue().stock(), entry.getValue().version()))
                    applied++;
            }
            if (applied > 0)
                getLogger().fine("[Sync] Reconciliation applied " + applied + " state(s) from database.");
        });
    }

    private void setupMetrics() {
        Metrics metrics = new Metrics(this, 18404);

        metrics.addCustomChart(new SimplePie("discord_bridge", () -> String.valueOf(Config.getInstance().getDiscordEnabled())));

        metrics.addCustomChart(new SimplePie("cross_server", () -> Config.getInstance().isCrossServerEnabled() ? "Enabled" : "Disabled"));

        if (Config.getInstance().getDiscordEnabled())
            metrics.addCustomChart(new SimplePie("linking_method", () -> Config.getInstance().getLinkingMethod().toString()));

        metrics.addCustomChart(new SimplePie("used_with_advancedgui", () -> String.valueOf(Bukkit.getPluginManager().getPlugin("AdvancedGUI") != null)));
        metrics.addCustomChart(new SingleLineChart("operations_per_hour", () -> Services.get().market().getOperationsLastHour()));
        metrics.addCustomChart(new AdvancedPie("players_linked_with_discord", new Callable<Map<String, Integer>>() {
            @Override
            public Map<String, Integer> call() {
                Map<String, Integer> valueMap = new HashMap<>();

                if (!Config.getInstance().getDiscordEnabled()) return valueMap;

                int linkedPlayers = getLinkedPlayers();
                valueMap.put("Linked", linkedPlayers);
                valueMap.put("Not linked", Bukkit.getOnlinePlayers().size() - linkedPlayers);
                return valueMap;
            }

            private int getLinkedPlayers() {
                int counter = 0;
                for (Player player : Bukkit.getOnlinePlayers())
                    if (Services.get().links().getUserDiscordID(player.getUniqueId()) != null) counter++;

                return counter;
            }
        }));
    }

    public static Economy getEconomy() { return economy; }

    public static Permission getPermissions() { return perms; }

    private boolean setupEconomy() {
        boolean artemis = com.artemis.market.managers.ArtemisEconomyHook.init(getServer());
        if (artemis) {
            getLogger().info("Hooked directly into ArtemisEconomy (ArtMoney).");
        }

        if (getServer().getPluginManager().getPlugin("Vault") != null) {
            RegisteredServiceProvider<Economy> rsp = getServer().getServicesManager().getRegistration(Economy.class);
            if (rsp != null) {
                economy = rsp.getProvider();
            }
        }

        return artemis || economy != null;
    }

    private boolean setupPermissions() {
        RegisteredServiceProvider<Permission> rsp = getServer().getServicesManager().getRegistration(Permission.class);
        if (rsp == null) return false;
        perms = rsp.getProvider();
        return perms != null;
    }

    private void createImagesFolder() {

        File imagesFolder = new File(getDataFolder(), "images");

        if (!imagesFolder.exists()) {
            boolean success = imagesFolder.mkdirs();
            if (!success) getLogger().warning("Failed to create images folder.");
        }
    }

    private void checkResources() {

        getLogger().info("Checking required layouts... ");
        getLogger().info("If you want to disable this procedure, set auto_resources_injection to false in the config.yml file.");

        File fileToReplace = new File(getDataFolder().getParent() + "/AdvancedGUI/layout/ArtemisMarket.json");

        if (!fileToReplace.exists()) {
            try {
                BufferedReader reader = new BufferedReader(new InputStreamReader(getResource("ArtemisMarket.json")));
                StringBuilder jsonContent = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    jsonContent.append(line);
                }
                reader.close();

                FileUtils.writeStringToFile(fileToReplace, jsonContent.toString(), "UTF-8");
            } catch (IOException e) {
                e.printStackTrace();
            }
            getLogger().info("Layout ArtemisMarket.json added.");

            LayoutManager.getInstance().shutdownSync();
            GuiWallManager.getInstance().shutdown();
            GuiItemManager.getInstance().shutdown();

            FoliaScheduler.runAsync(this, () -> {
                AdvancedGUI.getInstance().readConfig();
                VersionMediator.reload();
                LayoutManager.getInstance().reload(layout -> getLogger().severe("§cFailed to load layout: " + layout + " §7(see console for details)"));
                FoliaScheduler.runGlobal(AdvancedGUI.getInstance(), () -> {
                    GuiWallManager.getInstance().setup();
                    GuiItemManager.getInstance().setup();
                });
            });
        } else {
            getLogger().info("Layout (ArtemisMarket.json) present!");
        }
    }

}
