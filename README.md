# Bedrock Parity

A Paper plugin for servers that let Bedrock players join through [Geyser](https://geysermc.org/). It fixes things that work for Java players but not for Bedrock players.

It needs Floodgate or Geyser on the server (it uses them to tell which players are on Bedrock). Java players are never affected.

## Fixes

### Java-only enchantments in the anvil

Bedrock Edition has no Sweeping Edge, and it knows nothing about custom enchantments from datapacks or plugins. The Bedrock anvil screen decides by itself whether a combination does anything, so to a Bedrock player a Sweeping Edge book looks empty and the anvil gives no result ([Geyser #3661](https://github.com/GeyserMC/Geyser/issues/3661)).

With this plugin, Bedrock players use the anvil as usual: item in the first slot, book in the second, take the result.

How it works: while such a book sits in a Bedrock player's anvil, the plugin adds a stand-in enchantment that Bedrock does know (Unbreaking I, or another one if the item already has Unbreaking). That makes the Bedrock anvil offer the result. The stand-in:

- never ends up on the finished item,
- doesn't raise the XP cost the server charges (the Bedrock screen may show a cost 1 or 2 levels higher than what is taken),
- is removed from the book as soon as the book leaves the anvil.

It also covers books that mix a Java-only enchantment with ones the item already has at the same level, and combining two Java-only books into a higher level.

## Config

`plugins/BedrockParity/config.yml`. Restart the server after changing it.

| Setting | Default | What it does |
| --- | --- | --- |
| `java-enchantments-in-anvil` | `true` | The anvil fix above |

## Building

`./gradlew build` (needs a JDK 21 or newer). The jar is written to `build/libs/`.
