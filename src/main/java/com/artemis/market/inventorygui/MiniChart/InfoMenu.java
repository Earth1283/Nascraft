package com.artemis.market.inventorygui.MiniChart;

import com.artemis.market.ArtemisMarket;
import com.artemis.market.chart.price.ChartType;
import com.artemis.market.chart.price.ItemChartReduced;
import com.artemis.market.config.lang.Lang;
import com.artemis.market.config.lang.Message;
import com.artemis.market.inventorygui.BuySellMenu;
import com.artemis.market.inventorygui.CursorReturn;
import com.artemis.market.inventorygui.MarketMenuManager;
import com.artemis.market.inventorygui.MenuPage;
import com.artemis.market.market.unit.Item;
import com.artemis.market.scheduler.FoliaScheduler;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.entity.Player;
import org.bukkit.map.MapPalette;
import xyz.xenondevs.inventoryaccess.map.MapPatch;
import xyz.xenondevs.invui.gui.Gui;
import xyz.xenondevs.invui.gui.structure.Structure;
import xyz.xenondevs.invui.window.CartographyWindow;

import java.awt.image.BufferedImage;
import java.util.Arrays;

public class InfoMenu implements MenuPage {

    private final Player player;
    private final Item item;

    public InfoMenu(Player player, Item item) {
        this.player = player;
        this.item = item;

        open();
    }

    @Override
    public void open() {
        Component title = MiniMessage.miniMessage().deserialize(Lang.get().message(Message.GUI_INFO_TITLE));

        StatsItem statsItem = new StatsItem(item, ChartType.DAY);
        TimeFrameItem timeFrameItem = new TimeFrameItem(item, statsItem);

        Structure structure = new Structure(
                "I C")
                .addIngredient('I', statsItem)
                .addIngredient('C', timeFrameItem);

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
                MarketMenuManager.getInstance().setMenuOfPlayer(player, new BuySellMenu(player, item));
                FoliaScheduler.runAtEntityLater(ArtemisMarket.getInstance(), player, new Runnable() {
                    @Override
                    public void run() {
                        MarketMenuManager.getInstance().setMenuOfPlayer(player, new BuySellMenu(player, item));
                    }
                }, 1L);
            }
        }));

        window.updateMap(getMapPatch(item, ChartType.DAY));

        window.open();
    }

    @Override
    public void close() {

    }

    @Override
    public void update() {

    }

    public static MapPatch getMapPatch(Item item, ChartType type) {

        BufferedImage graphImage = ItemChartReduced.getImage(item, type);

        return new MapPatch(0, 0, 128, 128, MapPalette.imageToBytes(graphImage));
    }

}
