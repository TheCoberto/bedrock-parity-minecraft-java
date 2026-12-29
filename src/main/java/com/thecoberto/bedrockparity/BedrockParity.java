package com.thecoberto.bedrockparity;

import java.util.function.Predicate;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.geysermc.floodgate.api.FloodgateApi;
import org.geysermc.geyser.api.GeyserApi;

/** Fixes for things that work for Java players but not for Bedrock players who join through Geyser. */
public final class BedrockParity extends JavaPlugin {
	@Override
	public void onEnable() {
		saveDefaultConfig();
		getCommand("offhand").setExecutor(new OffhandCommand());
		Predicate<Player> bedrock = bedrockCheck();
		if (bedrock == null) {
			getLogger().warning("Neither Floodgate nor Geyser is installed, so there are no Bedrock players to fix anything for.");
			return;
		}
		if (getConfig().getBoolean("offhand-use", true)) {
			try {
				Bukkit.getPluginManager().registerEvents(new OffhandUse(this, bedrock), this);
			} catch (ReflectiveOperationException | LinkageError e) {
				getLogger().log(java.util.logging.Level.WARNING, "Off-hand use is off: this Minecraft version needs an update of BedrockParity.", e);
			}
		}
		if (getConfig().getBoolean("java-enchantments-in-anvil", true)) {
			Bukkit.getPluginManager().registerEvents(new JavaEnchantAnvil(this, bedrock), this);
		}
	}

	private Predicate<Player> bedrockCheck() {
		if (Bukkit.getPluginManager().isPluginEnabled("floodgate")) {
			return player -> FloodgateApi.getInstance().isFloodgatePlayer(player.getUniqueId());
		}
		if (Bukkit.getPluginManager().isPluginEnabled("Geyser-Spigot")) {
			return player -> GeyserApi.api().isBedrockPlayer(player.getUniqueId());
		}
		return null;
	}
}
