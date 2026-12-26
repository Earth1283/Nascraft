package com.artemis.market.managers;

import com.artemis.market.economy.EconomyEngine;
import com.artemis.market.economy.Shock;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Server;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;

/**
 * Runtime reflection bridge to {@code ArtemisNations} so {@code ArtemisMarket} can check territory ownership,
 * read Nation badges and item treasuries, protect Raider's Pickaxes, and react to raid breaches without a
 * compile-time dependency.
 */
public final class ArtemisNationsHook {

    public record NationBadge(UUID id, String name, String hexColor, int level) {}

    public record NationTreasuryData(
            UUID nationId,
            String nationName,
            String hexColor,
            int level,
            int members,
            int claims,
            boolean underRaid,
            Map<String, Long> items
    ) {}

    public record PriceQuote(String itemId, String displayName, double unitPrice) {}

    public record EvaluatedItem(
            String material,
            String itemId,
            String displayName,
            long amount,
            double unitPrice,
            double totalValue
    ) {}

    public record EvaluatedTreasury(
            NationTreasuryData nation,
            double totalValue,
            long totalItems,
            List<EvaluatedItem> items
    ) {}

    private static final String BREACH_EVENT_CLASS = "com.artemis.nations.event.NationRaidBreachEvent";

    private static volatile ArtemisNationsHook instance;

    private record TownyLink(Plugin plugin, Method foreign, Method id, Method name, Method color, Method level) {
        TownyLink(Plugin plugin) throws ReflectiveOperationException {
            this(plugin, plugin.getClass().getMethod("foreignTerritory", UUID.class, Location.class),
                    plugin.getClass().getMethod("playerNationId", UUID.class),
                    plugin.getClass().getMethod("playerNationName", UUID.class),
                    plugin.getClass().getMethod("playerNationColor", UUID.class),
                    plugin.getClass().getMethod("playerNationLevel", UUID.class));
        }
    }

    private final TownyLink towny;
    private final ClassLoader classLoader;
    private final Object claimsManager;
    private final Method ownerAtBlockMethod;
    private final Object nationManager;
    private final Method nationOfUuidMethod;
    private final Method nationIdMethod;
    private final Method nationNameMethod;
    private final Method nationColorMethod;
    private final Method nationLevelMethod;
    private final Method nationIsMemberMethod;
    private final Object treasuryManager;
    private final Method allTreasuriesMethod;

    private final Method snapNationIdMethod;
    private final Method snapNationNameMethod;
    private final Method snapColorMethod;
    private final Method snapLevelMethod;
    private final Method snapMembersMethod;
    private final Method snapClaimsMethod;
    private final Method snapUnderRaidMethod;
    private final Method snapItemsMethod;

    private ArtemisNationsHook(Plugin plugin) throws ReflectiveOperationException {
        this.towny = new TownyLink(plugin);
        this.classLoader = null;
        this.claimsManager = this.nationManager = this.treasuryManager = null;
        this.ownerAtBlockMethod = this.nationOfUuidMethod = this.nationIdMethod = this.nationNameMethod =
                this.nationColorMethod = this.nationLevelMethod = this.nationIsMemberMethod = this.allTreasuriesMethod =
                this.snapNationIdMethod = this.snapNationNameMethod = this.snapColorMethod = this.snapLevelMethod =
                this.snapMembersMethod = this.snapClaimsMethod = this.snapUnderRaidMethod = this.snapItemsMethod = null;
    }

    private ArtemisNationsHook(Object plugin, ClassLoader cl) throws ReflectiveOperationException {
        Objects.requireNonNull(plugin, "nationsPlugin");
        this.towny = null;
        this.classLoader = cl;

        Class<?> pluginCls = plugin.getClass();
        this.claimsManager = pluginCls.getMethod("claims").invoke(plugin);
        this.ownerAtBlockMethod = claimsManager.getClass().getMethod("ownerAt", Block.class);

        this.nationManager = pluginCls.getMethod("nations").invoke(plugin);
        this.nationOfUuidMethod = nationManager.getClass().getMethod("of", UUID.class);

        Class<?> nationCls = Class.forName("com.artemis.nations.nation.Nation", false, cl);
        this.nationIdMethod = nationCls.getMethod("id");
        this.nationNameMethod = nationCls.getMethod("name");
        this.nationColorMethod = nationCls.getMethod("color");
        this.nationLevelMethod = nationCls.getMethod("level");
        this.nationIsMemberMethod = nationCls.getMethod("isMember", UUID.class);

        this.treasuryManager = pluginCls.getMethod("treasury").invoke(plugin);
        this.allTreasuriesMethod = treasuryManager.getClass().getMethod("allTreasuries");

        Class<?> snapCls = Class.forName("com.artemis.nations.treasury.TreasuryManager$TreasurySnapshot", false, cl);
        this.snapNationIdMethod = snapCls.getMethod("nationId");
        this.snapNationNameMethod = snapCls.getMethod("nationName");
        this.snapColorMethod = snapCls.getMethod("color");
        this.snapLevelMethod = snapCls.getMethod("level");
        this.snapMembersMethod = snapCls.getMethod("members");
        this.snapClaimsMethod = snapCls.getMethod("claims");
        this.snapUnderRaidMethod = snapCls.getMethod("underRaid");
        this.snapItemsMethod = snapCls.getMethod("items");
    }

    public static boolean init(Server server) {
        if (server == null) {
            instance = null;
            return false;
        }
        Plugin extension = server.getPluginManager().getPlugin("ArtemisTowny");
        if (extension != null && extension.isEnabled()) {
            try {
                instance = new ArtemisNationsHook(extension);
                return true;
            } catch (ReflectiveOperationException e) {
                instance = null;
                extension.getLogger().log(java.util.logging.Level.SEVERE, "Market territory integration failed", e);
                return false;
            }
        }
        Plugin plugin = server.getPluginManager().getPlugin("ArtemisNations");
        if (plugin == null || !plugin.isEnabled()) {
            instance = null;
            return false;
        }
        return bindPlugin(plugin, plugin.getClass().getClassLoader());
    }

    public static boolean bindPlugin(Object nationsPlugin, ClassLoader cl) {
        if (nationsPlugin == null) {
            instance = null;
            return false;
        }
        try {
            ClassLoader loader = cl != null ? cl : nationsPlugin.getClass().getClassLoader();
            instance = new ArtemisNationsHook(nationsPlugin, loader);
            return true;
        } catch (ReflectiveOperationException e) {
            instance = null;
            return false;
        }
    }

    public static ArtemisNationsHook get() {
        return instance;
    }

    public static boolean isAvailable() {
        return instance != null;
    }

    public static boolean itemTreasuriesAvailable() {
        ArtemisNationsHook current = instance;
        return current != null && current.towny == null;
    }

    public static void reset() {
        instance = null;
    }

    public boolean isForeignTerritory(Player player, Block block) {
        if (player == null || block == null) return false;
        if (towny != null) {
            try {
                return Boolean.TRUE.equals(towny.foreign().invoke(towny.plugin(), player.getUniqueId(), block.getLocation()));
            } catch (ReflectiveOperationException e) {
                return true;
            }
        }
        try {
            Object owner = ownerAtBlockMethod.invoke(claimsManager, block);
            if (owner == null) return false;
            return !Boolean.TRUE.equals(nationIsMemberMethod.invoke(owner, player.getUniqueId()));
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }

    public NationBadge nationOf(UUID playerUuid) {
        if (playerUuid == null) return null;
        if (towny != null) {
            try {
                UUID id = (UUID) towny.id().invoke(towny.plugin(), playerUuid);
                if (id == null) return null;
                return new NationBadge(id, (String) towny.name().invoke(towny.plugin(), playerUuid),
                        (String) towny.color().invoke(towny.plugin(), playerUuid),
                        (Integer) towny.level().invoke(towny.plugin(), playerUuid));
            } catch (ReflectiveOperationException e) {
                return null;
            }
        }
        try {
            Object nation = nationOfUuidMethod.invoke(nationManager, playerUuid);
            if (nation == null) return null;
            UUID id = (UUID) nationIdMethod.invoke(nation);
            String name = (String) nationNameMethod.invoke(nation);
            int color = ((Number) nationColorMethod.invoke(nation)).intValue();
            int level = ((Number) nationLevelMethod.invoke(nation)).intValue();
            return new NationBadge(id, name, formatHex(color), level);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public List<NationTreasuryData> allTreasuries() {
        if (towny != null) return List.of();
        try {
            List<?> raw = (List<?>) allTreasuriesMethod.invoke(treasuryManager);
            if (raw == null || raw.isEmpty()) return List.of();
            List<NationTreasuryData> out = new ArrayList<>(raw.size());
            for (Object snap : raw) {
                UUID id = (UUID) snapNationIdMethod.invoke(snap);
                String name = (String) snapNationNameMethod.invoke(snap);
                int color = ((Number) snapColorMethod.invoke(snap)).intValue();
                int level = ((Number) snapLevelMethod.invoke(snap)).intValue();
                int members = ((Number) snapMembersMethod.invoke(snap)).intValue();
                int claims = ((Number) snapClaimsMethod.invoke(snap)).intValue();
                boolean underRaid = Boolean.TRUE.equals(snapUnderRaidMethod.invoke(snap));
                Map<String, Long> items = (Map<String, Long>) snapItemsMethod.invoke(snap);
                Map<String, Long> copy = items == null ? Map.of() : new LinkedHashMap<>(items);
                out.add(new NationTreasuryData(id, name, formatHex(color), level, members, claims, underRaid, copy));
            }
            return out;
        } catch (ReflectiveOperationException e) {
            return List.of();
        }
    }

    public void registerRaidShockListener(Plugin marketPlugin) {
        if (marketPlugin == null || towny != null) return;
        try {
            Class<? extends Event> eventClass = Class.forName(BREACH_EVENT_CLASS, false, classLoader).asSubclass(Event.class);
            Listener marker = new Listener() {};
            Bukkit.getPluginManager().registerEvent(
                    eventClass,
                    marker,
                    EventPriority.MONITOR,
                    (l, event) -> {
                        if (!eventClass.isInstance(event) || !EconomyEngine.active()) return;
                        EconomyEngine engine = EconomyEngine.get();
                        boolean hasMarketSurge = engine.activeShocks().stream()
                                .anyMatch(s -> s.category() == null && (s.kind() == Shock.Kind.BOOM || s.kind() == Shock.Kind.SHORTAGE));
                        if (!hasMarketSurge) {
                            engine.triggerShock(null, 5.0, 2.0);
                        }
                    },
                    marketPlugin,
                    true
            );
        } catch (ClassNotFoundException | ClassCastException ignored) {
        }
    }

    public static EvaluatedTreasury evaluate(NationTreasuryData data, Function<String, PriceQuote> priceLookup) {
        List<EvaluatedItem> evaluated = new ArrayList<>(data.items().size());
        double totalValue = 0.0;
        long totalItems = 0L;

        for (var entry : data.items().entrySet()) {
            long amount = entry.getValue() == null ? 0L : entry.getValue();
            if (amount <= 0) continue;
            totalItems += amount;
            PriceQuote quote = priceLookup == null ? null : priceLookup.apply(entry.getKey());
            String itemId = quote != null ? quote.itemId() : null;
            String displayName = quote != null && quote.displayName() != null ? quote.displayName() : formatMaterial(entry.getKey());
            double unitPrice = quote != null && Double.isFinite(quote.unitPrice()) ? Math.max(0.0, quote.unitPrice()) : 0.0;
            double value = ArtemisEconomyHook.roundTwoDecimals(unitPrice * amount);
            totalValue += value;
            evaluated.add(new EvaluatedItem(entry.getKey(), itemId, displayName, amount, unitPrice, value));
        }

        evaluated.sort(Comparator.comparingDouble(EvaluatedItem::totalValue).reversed()
                .thenComparing(Comparator.comparingLong(EvaluatedItem::amount).reversed())
                .thenComparing(EvaluatedItem::material));

        return new EvaluatedTreasury(data, ArtemisEconomyHook.roundTwoDecimals(totalValue), totalItems, evaluated);
    }

    public static boolean isRaidersPickaxe(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        try {
            if (!stack.hasItemMeta()) return false;
            var meta = stack.getItemMeta();
            if (meta == null) return false;
            return meta.getPersistentDataContainer().has(
                    new NamespacedKey("artemisnations", "raiders_pickaxe"),
                    PersistentDataType.STRING
            );
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String formatHex(int color) {
        return String.format("#%06X", color & 0xFFFFFF);
    }

    private static String formatMaterial(String material) {
        if (material == null || material.isBlank()) return "";
        String[] parts = material.toLowerCase(java.util.Locale.ROOT).split("_");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (parts[i].isEmpty()) continue;
            if (i > 0) sb.append(' ');
            sb.append(Character.toUpperCase(parts[i].charAt(0))).append(parts[i].substring(1));
        }
        return sb.toString();
    }
}
