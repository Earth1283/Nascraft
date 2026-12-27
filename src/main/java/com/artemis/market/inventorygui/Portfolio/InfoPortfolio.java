package com.artemis.market.inventorygui.Portfolio;

import com.artemis.market.ArtemisMarket;
import com.artemis.market.chart.portfolio.PortfolioCompositionChart;
import com.artemis.market.chart.portfolio.PortfolioEvolutionChart;
import com.artemis.market.config.lang.Lang;
import com.artemis.market.config.lang.Message;
import com.artemis.market.inventorygui.CursorReturn;
import com.artemis.market.inventorygui.MenuPage;
import com.artemis.market.portfolio.Portfolio;
import com.artemis.market.scheduler.FoliaScheduler;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.map.MapPalette;
import org.bukkit.metadata.FixedMetadataValue;
import xyz.xenondevs.inventoryaccess.map.MapPatch;
import xyz.xenondevs.invui.gui.Gui;
import xyz.xenondevs.invui.gui.structure.Structure;
import xyz.xenondevs.invui.window.CartographyWindow;

import java.awt.image.BufferedImage;
import java.util.Arrays;

public class InfoPortfolio implements MenuPage {

    private Player player;
    private Portfolio portfolio;
    private ModeItem modeItem;

    public InfoPortfolio(Portfolio portfolio, Player player) {
        this.portfolio = portfolio;
        this.player = player;

        open();
    }

    @Override
    public void open() {
        Component title = MiniMessage.miniMessage().deserialize(Lang.get().message(Message.PORTFOLIO_COMPOSITION_TITLE));

        this.modeItem = new ModeItem(portfolio);
        PortfolioStatsItem stats = new PortfolioStatsItem(portfolio, player, modeItem);

        Structure structure = new Structure(
                "I C")
                .addIngredient('I', modeItem)
                .addIngredient('C', stats);

        Gui gui = Gui.normal()
                .setStructure(structure)
                .build();

        CartographyWindow window = CartographyWindow.single()
                .setViewer(player)
                .setTitle(LegacyComponentSerializer.legacySection().serialize(title))
                .setGui(gui)
                .build();

        window.setCloseHandlers(Arrays.asList(() -> CursorReturn.toPlayer(player), new Runnable() {
            @Override
            public void run() {
                Component title = MiniMessage.miniMessage().deserialize(Lang.get().message(Message.PORTFOLIO_TITLE));

                Inventory inventory = Bukkit.createInventory(player, 45, LegacyComponentSerializer.legacySection().serialize(title));
                player.openInventory(inventory);
                player.setMetadata("ArtemisMarketPortfolio", new FixedMetadataValue(ArtemisMarket.getInstance(),false));

                PortfolioInventory.getInstance().updatePortfolioInventory(player);

                FoliaScheduler.runAtEntityLater(ArtemisMarket.getInstance(), player, new Runnable() {
                    @Override
                    public void run() {
                        Component title = MiniMessage.miniMessage().deserialize(Lang.get().message(Message.PORTFOLIO_TITLE));

                        Inventory inventory = Bukkit.createInventory(player, 45, LegacyComponentSerializer.legacySection().serialize(title));
                        player.openInventory(inventory);
                        player.setMetadata("ArtemisMarketPortfolio", new FixedMetadataValue(ArtemisMarket.getInstance(),false));

                        PortfolioInventory.getInstance().updatePortfolioInventory(player);

                    }
                }, 1L);
            }
        }));

        window.updateMap(getMapPatchComposition(portfolio));

        window.open();
    }

    @Override
    public void close() {

    }

    @Override
    public void update() {

    }

    public static MapPatch getMapPatchComposition(Portfolio portfolio) {

        BufferedImage graphImage = PortfolioCompositionChart.getImage(portfolio, 128, 128);
        
        return new MapPatch(0, 0, 128, 128, MapPalette.imageToBytes(graphImage));
    }

    public static MapPatch getMapPatchEvolution(Portfolio portfolio) {

        BufferedImage graphImage = PortfolioEvolutionChart.getImage(portfolio, 128, 128);

        return new MapPatch(0, 0, 128, 128, MapPalette.imageToBytes(graphImage));
    }
}
