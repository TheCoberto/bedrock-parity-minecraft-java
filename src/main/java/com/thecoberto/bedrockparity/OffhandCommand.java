package com.thecoberto.bedrockparity;

import org.bukkit.GameMode;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.PlayerInventory;

import java.util.List;

/**
 * /offhand: swaps the main hand and off-hand items, like pressing F on Java. Bedrock has no button
 * for it. It fires the same event as the key, so anything that blocks the key blocks this too.
 */
final class OffhandCommand implements TabExecutor {
	@Override
	public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
		if (!(sender instanceof Player player)) {
			sender.sendMessage("Only players can use this.");
			return true;
		}
		if (player.isDead() || player.getGameMode() == GameMode.SPECTATOR) {
			return true;
		}
		PlayerInventory inventory = player.getInventory();
		// The event takes the items as they will be after the swap
		PlayerSwapHandItemsEvent event = new PlayerSwapHandItemsEvent(player,
				inventory.getItemInOffHand().clone(), inventory.getItemInMainHand().clone());
		if (!event.callEvent()) {
			return true;
		}
		inventory.setItemInMainHand(event.getMainHandItem());
		inventory.setItemInOffHand(event.getOffHandItem());
		// Like the key: stops eating, blocking or drawing a bow
		player.clearActiveItem();
		return true;
	}

	@Override
	public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
		return List.of();
	}
}
