package com.thecoberto.bedrockparity;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Vector;

/**
 * Lets Bedrock players use the item in their off-hand.
 *
 * <p>A Java client tries the main hand first and, if that does nothing, the off-hand. Geyser only
 * ever sends the main hand (except for shields), so food, rockets or torches in a Bedrock player's
 * off-hand do nothing. When a Bedrock player's main hand item has no use of its own, this makes the
 * server handle the off-hand use as if the client had sent it, so protection plugins see it too.
 */
final class OffhandUse implements Listener {
	/** Java's own delay between uses while the button is held. */
	private static final int REPEAT_TICKS = 4;
	/**
	 * Items used by holding and letting go. The client doesn't know it is using its off-hand, so it
	 * never says when the player lets go. Geyser handles shields itself.
	 */
	private static final Set<String> HOLD_AND_RELEASE =
			Set.of("BOW", "CROSSBOW", "TRIDENT", "SHIELD", "SPYGLASS", "BRUSH", "GOAT_HORN");

	private record Click(Block block, BlockFace face, Vector position, BlockData before, ItemStack mainHand) {}

	private final Plugin plugin;
	private final Predicate<Player> bedrock;
	private final HandUse handUse;
	/** Clicks waiting for the end of the tick; one tap can arrive as a block click and an air click. */
	private final Map<UUID, Click> pending = new HashMap<>();
	private final Map<UUID, Integer> lastUse = new HashMap<>();
	/** Players eating or drinking from the off-hand because of this class. */
	private final Set<UUID> consuming = new java.util.HashSet<>();

	OffhandUse(Plugin plugin, Predicate<Player> bedrock) throws ReflectiveOperationException {
		this.plugin = plugin;
		this.bedrock = bedrock;
		this.handUse = new HandUse();
	}

	@EventHandler(priority = EventPriority.MONITOR)
	public void onInteract(PlayerInteractEvent event) {
		if (event.getHand() != EquipmentSlot.HAND || !event.getAction().isRightClick()) {
			return;
		}
		Player player = event.getPlayer();
		ItemStack offHand = player.getInventory().getItemInOffHand();
		if (offHand.isEmpty() || isHoldAndRelease(offHand) || !bedrock.test(player)) {
			return;
		}
		UUID id = player.getUniqueId();
		// For a tap in the air with a block in reach, the server reports that block with its use denied
		boolean blockClick = event.getAction() == Action.RIGHT_CLICK_BLOCK
				&& event.useInteractedBlock() != Event.Result.DENY;
		// Another plugin took this click, or the main hand item does something by itself
		if (event.useItemInHand() == Event.Result.DENY
				|| !isIdle(player.getInventory().getItemInMainHand(), blockClick)) {
			// Also covers the other half of the same tap
			pending.put(id, null);
			Bukkit.getScheduler().runTask(plugin, () -> pending.remove(id));
			return;
		}
		Block block = blockClick ? event.getClickedBlock() : null;
		if (pending.containsKey(id)) {
			Click earlier = pending.get(id);
			if (earlier != null && earlier.block() == null && block != null) {
				pending.put(id, click(event, block));
			}
			return;
		}
		pending.put(id, click(event, block));
		Bukkit.getScheduler().runTask(plugin, () -> {
			Click click = pending.remove(id);
			if (click != null) {
				use(player, click);
			}
		});
	}

	@SuppressWarnings("deprecation") // The clicked position has no replacement in this event
	private static Click click(PlayerInteractEvent event, Block block) {
		return new Click(block, event.getBlockFace(), event.getClickedPosition(),
				block == null ? null : block.getBlockData(),
				event.getPlayer().getInventory().getItemInMainHand().clone());
	}

	private void use(Player player, Click click) {
		ItemStack offHand = player.getInventory().getItemInOffHand();
		if (!player.isOnline() || player.isDead() || player.getGameMode() == GameMode.SPECTATOR
				|| player.isHandRaised() || offHand.isEmpty() || isHoldAndRelease(offHand)) {
			return;
		}
		int now = Bukkit.getCurrentTick();
		Integer last = lastUse.get(player.getUniqueId());
		if (last != null && now - last < REPEAT_TICKS) {
			return;
		}
		// The main hand did something after all, such as making a path or stripping a log
		if (!player.getInventory().getItemInMainHand().equals(click.mainHand())) {
			return;
		}
		Block block = click.block();
		if (block != null) {
			if (!block.getBlockData().equals(click.before())
					|| (block.getType().isInteractable() && !player.isSneaking())) {
				return;
			}
		}
		lastUse.put(player.getUniqueId(), now);
		try {
			if (block != null) {
				ItemStack before = offHand.clone();
				handUse.useOn(player, block, click.face(), click.position());
				boolean placed = before.getType().isBlock() && !before.getType().isEdible();
				if (placed || before.getType() == Material.FIREWORK_ROCKET
						|| !before.equals(player.getInventory().getItemInOffHand())) {
					return;
				}
			}
			handUse.use(player);
			if (player.isHandRaised() && player.getHandRaised() == EquipmentSlot.OFF_HAND) {
				consuming.add(player.getUniqueId());
			}
		} catch (ReflectiveOperationException e) {
			plugin.getLogger().log(java.util.logging.Level.WARNING, "Couldn't use the off-hand item of " + player.getName(), e);
		}
	}

	private static boolean isHoldAndRelease(ItemStack item) {
		String type = item.getType().name();
		return HOLD_AND_RELEASE.contains(type) || type.endsWith("_SPEAR");
	}

	/** Whether right-clicking with this item does nothing, so Java would go on to the off-hand. */
	private boolean isIdle(ItemStack item, boolean blockClick) {
		if (item.isEmpty()) {
			return true;
		}
		if (handUse.hasUse(item)) {
			return false;
		}
		// Tools only change some blocks; use() checks whether this one changed
		String type = item.getType().name();
		boolean tool = type.endsWith("_AXE") || type.endsWith("_SHOVEL") || type.endsWith("_HOE");
		return !blockClick || tool || !handUse.hasUseOnBlock(item);
	}

	// A Java player can't fight, mine or switch items while eating. The Bedrock client doesn't know
	// it is eating, so doing any of those stops the eating instead.

	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onAttack(EntityDamageByEntityEvent event) {
		if (event.getDamager() instanceof Player player) {
			stopConsuming(player);
		}
	}

	@EventHandler(priority = EventPriority.MONITOR)
	public void onMine(BlockDamageEvent event) {
		stopConsuming(event.getPlayer());
	}

	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onSwitch(PlayerItemHeldEvent event) {
		stopConsuming(event.getPlayer());
	}

	private void stopConsuming(Player player) {
		if (consuming.remove(player.getUniqueId()) && player.isHandRaised()
				&& player.getHandRaised() == EquipmentSlot.OFF_HAND) {
			player.clearActiveItem();
		}
	}

	@EventHandler
	public void onQuit(PlayerQuitEvent event) {
		UUID id = event.getPlayer().getUniqueId();
		pending.remove(id);
		lastUse.remove(id);
		consuming.remove(id);
	}
}
