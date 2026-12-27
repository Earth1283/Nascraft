# Artemis Market

Dynamic supply-and-demand item market, economy engine, and web dashboard for **Artemis SMP** (Paper 1.21+ / Folia, Java 21).

Based on [Nascraft](https://github.com/Earth1283/Nascraft) by bounser.

## Features

- **Dynamic Market**: Live supply-and-demand pricing, limit orders, portfolios, price alerts, and sell wands.
- **Economy Engine**: Treasury management, market shocks, and citizen dividends (UBI) configured in `economy.yml`.
- **Web Dashboard**: Built-in live market dashboard (`website.enabled: true` in `config.yml`).
- **Integrations**: Vault (compatible with ArtemisEconomy), PlaceholderAPI (`%artemismarket_*%`), DiscordSRV / JDA, AdvancedGUI, and Redis + MySQL cross-server sync.

## Commands & Permissions

| Command | Alias | Permission | What it does |
|---|---|---|---|
| `/artemismarket` | `/am` | `artemismarket.admin` | Admin commands (`reload`, `edit`, `stop`, `resume`, `info`, `save`, `logs`, `forgivedebt`, `migrate`) |
| `/market` | `/shop` | `artemismarket.market` | Open the market GUI or trade items |
| `/portfolio` | `/p` | `artemismarket.portfolio` | View your portfolio |
| `/economy` | `/eco` | `artemismarket.economy` | View the server economy overview (`artemismarket.economy.admin` for admin subcommands) |
| `/webcode` | — | `artemismarket.web` | Get a one-time login code for the web dashboard |
| `/sellhand` | `/asellhand` | `artemismarket.sellhand` | Sell the item in your hand |
| `/sellall` | `/asellall` | `artemismarket.sellall` | Sell all matching items |
| `/sellmenu` | `/sell` | `artemismarket.sellmenu` | Open the sell inventory menu |

## Menu windows

- **Library versions:** Minecraft 1.21.11 needs InvUI 1.49 and an AnvilGUI 1.10.13 snapshot, because no AnvilGUI release supports it yet. The snapshot is pinned so that a build never picks up another one.
- **Text inputs** open with `TextInputs.open(player, new AnvilGUI.Builder()...)`, never with the builder's own `open`. AnvilGUI deletes the item on the player's cursor when its window closes; `TextInputs` hands it back first. When the plugin stops, it closes the open inputs while listeners still run, because the server only disconnects players later.
- **Cancelling:** a text input closes on Esc; pass a third argument to return to the previous menu. Don't use AnvilGUI's `preventClose()`: it reopens the input in a new inventory that `TextInputs` doesn't know.
- **InvUI windows** need `CursorReturn.toPlayer(player)` as their first close handler.
- **Only our own windows:** `TextInputs` compares the closing inventory with the one it opened. Reacting to every closing window would let players take items out of other plugins' menus.

## Build

From `artemis-market/`, run with JDK 21:

```sh
./gradlew build
```

The shaded plugin JAR is written to `build/libs/ArtemisMarket-1.9.2.jar`.
