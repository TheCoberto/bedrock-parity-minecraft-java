# Bedrock Parity

A Paper plugin for servers that let Bedrock players join through [Geyser](https://geysermc.org/). It fixes things that work for Java players but not for Bedrock players.

It needs Floodgate or Geyser on the server (it uses them to tell which players are on Bedrock). The fixes never affect Java players.

## Fixes

### Java-only enchantments in the anvil

Bedrock Edition has no Sweeping Edge, and it knows nothing about custom enchantments from datapacks or plugins. The Bedrock anvil screen decides by itself whether a combination does anything, so to a Bedrock player a Sweeping Edge book looks empty and the anvil gives no result ([Geyser #3661](https://github.com/GeyserMC/Geyser/issues/3661)).

With this plugin, Bedrock players use the anvil as usual: item in the first slot, book in the second, take the result.

How it works: while such a book sits in a Bedrock player's anvil, the plugin adds a stand-in enchantment that Bedrock does know (Unbreaking I, or another one if the item already has Unbreaking). That makes the Bedrock anvil offer the result. The stand-in:

- never ends up on the finished item,
- doesn't raise the XP cost the server charges (the Bedrock screen may show a cost 1 or 2 levels higher than what is taken),
- is removed from the book as soon as the book leaves the anvil.

It also covers books that mix a Java-only enchantment with ones the item already has at the same level, and combining two Java-only books into a higher level.

### `/offhand`

Bedrock has no button for moving an item to the off-hand, and its inventory screen only accepts a few items there. `/offhand` swaps the main hand and off-hand items, like pressing F on Java. It works for any item, and anything that blocks the F key (a minigame, for example) blocks the command too.

Everyone can use it, Java players included; the permission is `bedrockparity.offhand`. If a combat plugin blocks commands during fights, add `offhand` to its allowed commands so Bedrock players can swap in a fight like Java players can.

## Config

`plugins/BedrockParity/config.yml`. Restart the server after changing it.

| Setting | Default | What it does |
| --- | --- | --- |
| `java-enchantments-in-anvil` | `true` | The anvil fix above |

## Building

`./gradlew build` (needs a JDK 21 or newer). The jar is written to `build/libs/`.
