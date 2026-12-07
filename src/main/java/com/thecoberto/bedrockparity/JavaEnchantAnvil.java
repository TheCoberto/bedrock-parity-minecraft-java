package com.thecoberto.bedrockparity;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Predicate;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.AnvilInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

/**
 * Lets Bedrock players apply enchanted books whose enchantments Bedrock doesn't have (Sweeping
 * Edge, and any custom enchantment) in a normal anvil.
 *
 * <p>The Bedrock client decides by itself whether an anvil combination does anything. It can't see
 * a Java-only enchantment, so a Sweeping Edge book looks empty and the anvil offers no result.
 * While such a book sits in a Bedrock player's anvil, this adds a "stand-in" enchantment the client
 * does know (Unbreaking I, usually) so the client offers the result. The stand-in never reaches the
 * finished item, its XP cost is taken back off, and it is removed from the book as soon as the book
 * leaves the anvil.
 */
final class JavaEnchantAnvil implements Listener {
	/** Stand-ins in order of preference, with the levels each adds to the anvil cost from a book. */
	private static final Map<Enchantment, Integer> STAND_INS = new LinkedHashMap<>();

	static {
		STAND_INS.put(Enchantment.UNBREAKING, 1);
		STAND_INS.put(Enchantment.MENDING, 2);
		STAND_INS.put(Enchantment.KNOCKBACK, 1);
		STAND_INS.put(Enchantment.LOOTING, 2);
		STAND_INS.put(Enchantment.FIRE_ASPECT, 2);
	}

	private final Plugin plugin;
	private final Predicate<Player> bedrock;
	/** On a book: the key of the stand-in enchantment this plugin added to it. */
	private final NamespacedKey standInKey;

	JavaEnchantAnvil(Plugin plugin, Predicate<Player> bedrock) {
		this.plugin = plugin;
		this.bedrock = bedrock;
		this.standInKey = new NamespacedKey(plugin, "anvil_stand_in");
	}

	@EventHandler(priority = EventPriority.HIGHEST)
	public void onPrepare(PrepareAnvilEvent event) {
		if (!(event.getView().getPlayer() instanceof Player player) || !bedrock.test(player)) return;
		AnvilInventory anvil = event.getInventory();
		ItemStack target = anvil.getFirstItem();
		ItemStack book = anvil.getSecondItem();
		Enchantment standIn = standInOn(book);
		boolean wanted = needsStandIn(target, book);
		if (standIn == null) {
			if (wanted) Bukkit.getScheduler().runTask(plugin, () -> refresh(player, anvil));
			return;
		}
		if (!wanted || level(target, standIn) > 0) {
			Bukkit.getScheduler().runTask(plugin, () -> refresh(player, anvil));
			return;
		}
		// The stand-in is doing its job: keep it out of the result and out of the price.
		ItemStack result = event.getResult();
		if (result == null || result.isEmpty()) return;
		result = result.clone();
		removeEnchant(result, standIn);
		event.setResult(result);
		int cost = event.getView().getRepairCost();
		event.getView().setRepairCost(Math.max(1, cost - STAND_INS.getOrDefault(standIn, 0)));
	}

	/** Adds, swaps or removes the stand-in on the book in the anvil's second slot. */
	private void refresh(Player player, AnvilInventory anvil) {
		if (!player.isOnline() || !anvil.equals(player.getOpenInventory().getTopInventory())) return;
		ItemStack target = anvil.getFirstItem();
		ItemStack book = anvil.getSecondItem();
		if (book == null || book.isEmpty()) return;
		Enchantment current = standInOn(book);
		boolean wanted = needsStandIn(target, book);
		if (current != null) {
			// Not needed any more, or the first item changed to one that already has it. Removing
			// it re-runs the anvil, which picks a new stand-in if one is still wanted.
			if (!wanted || level(target, current) > 0) anvil.setSecondItem(strip(book.clone()));
			return;
		}
		if (!wanted) return;
		Enchantment pick = pickStandIn(target, book);
		if (pick == null) return;
		ItemStack marked = book.clone();
		EnchantmentStorageMeta meta = (EnchantmentStorageMeta) marked.getItemMeta();
		meta.addStoredEnchant(pick, 1, true);
		meta.getPersistentDataContainer().set(standInKey, PersistentDataType.STRING, pick.getKey().toString());
		marked.setItemMeta(meta);
		anvil.setSecondItem(marked);
	}

	/**
	 * True when the book would add a Java-only enchantment to the first item, and nothing else on
	 * the book would make the Bedrock client offer a result by itself.
	 */
	private boolean needsStandIn(ItemStack target, ItemStack book) {
		if (target == null || target.isEmpty() || book == null || book.getType() != Material.ENCHANTED_BOOK) return false;
		if (!(book.getItemMeta() instanceof EnchantmentStorageMeta meta)) return false;
		Enchantment standIn = standInOn(book);
		boolean javaOnly = false;
		for (Map.Entry<Enchantment, Integer> stored : meta.getStoredEnchants().entrySet()) {
			Enchantment enchant = stored.getKey();
			if (enchant.equals(standIn) || !fits(enchant, target)) continue;
			int has = level(target, enchant);
			int adds = stored.getValue();
			boolean changes = adds > has || (adds == has && has < enchant.getMaxLevel());
			if (!changes) continue;
			if (!javaOnly(enchant)) return false;
			javaOnly = true;
		}
		return javaOnly;
	}

	private Enchantment pickStandIn(ItemStack target, ItemStack book) {
		EnchantmentStorageMeta meta = (EnchantmentStorageMeta) book.getItemMeta();
		for (Enchantment candidate : STAND_INS.keySet()) {
			if (meta.hasStoredEnchant(candidate) || level(target, candidate) > 0 || !fits(candidate, target)) continue;
			if (enchants(target).keySet().stream().anyMatch(candidate::conflictsWith)) continue;
			return candidate;
		}
		return null;
	}

	/** Sweeping Edge is the one vanilla enchantment Bedrock lacks; it knows no custom ones. */
	private static boolean javaOnly(Enchantment enchant) {
		NamespacedKey key = enchant.getKey();
		return !NamespacedKey.MINECRAFT.equals(key.getNamespace()) || enchant.equals(Enchantment.SWEEPING_EDGE);
	}

	private static boolean fits(Enchantment enchant, ItemStack target) {
		return target.getType() == Material.ENCHANTED_BOOK || enchant.canEnchantItem(target);
	}

	private static Map<Enchantment, Integer> enchants(ItemStack item) {
		if (item.getItemMeta() instanceof EnchantmentStorageMeta meta) return meta.getStoredEnchants();
		return item.getEnchantments();
	}

	private static int level(ItemStack item, Enchantment enchant) {
		return item == null ? 0 : enchants(item).getOrDefault(enchant, 0);
	}

	private static void removeEnchant(ItemStack item, Enchantment enchant) {
		ItemMeta meta = item.getItemMeta();
		if (meta instanceof EnchantmentStorageMeta stored) stored.removeStoredEnchant(enchant);
		else if (meta != null) meta.removeEnchant(enchant);
		item.setItemMeta(meta);
	}

	/** The stand-in this plugin put on the book, or null. */
	private Enchantment standInOn(ItemStack book) {
		if (book == null || book.getType() != Material.ENCHANTED_BOOK || !book.hasItemMeta()) return null;
		String id = book.getItemMeta().getPersistentDataContainer().get(standInKey, PersistentDataType.STRING);
		NamespacedKey key = id == null ? null : NamespacedKey.fromString(id);
		return key == null ? null : Registry.ENCHANTMENT.get(key);
	}

	/** Removes the stand-in from the book, if it has one. Returns the same stack. */
	private ItemStack strip(ItemStack book) {
		if (book == null || book.getType() != Material.ENCHANTED_BOOK || !book.hasItemMeta()) return book;
		EnchantmentStorageMeta meta = (EnchantmentStorageMeta) book.getItemMeta();
		if (!meta.getPersistentDataContainer().has(standInKey, PersistentDataType.STRING)) return book;
		Enchantment standIn = standInOn(book);
		if (standIn != null) meta.removeStoredEnchant(standIn);
		meta.getPersistentDataContainer().remove(standInKey);
		book.setItemMeta(meta);
		return book;
	}

	private boolean hasStandIn(ItemStack item) {
		return item != null && item.getType() == Material.ENCHANTED_BOOK && item.hasItemMeta()
				&& item.getItemMeta().getPersistentDataContainer().has(standInKey, PersistentDataType.STRING);
	}

	/** Cleans every book that left the anvil: on the cursor or anywhere in the player's inventory. */
	private void stripCarried(Player player) {
		if (hasStandIn(player.getItemOnCursor())) player.setItemOnCursor(strip(player.getItemOnCursor().clone()));
		PlayerInventory inventory = player.getInventory();
		for (int slot = 0; slot < inventory.getSize(); slot++) {
			ItemStack item = inventory.getItem(slot);
			if (hasStandIn(item)) inventory.setItem(slot, strip(item.clone()));
		}
	}

	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onClick(InventoryClickEvent event) {
		if (event.getView().getTopInventory() instanceof AnvilInventory && event.getWhoClicked() instanceof Player player) {
			Bukkit.getScheduler().runTask(plugin, () -> stripCarried(player));
		}
	}

	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onDrag(InventoryDragEvent event) {
		if (event.getView().getTopInventory() instanceof AnvilInventory && event.getWhoClicked() instanceof Player player) {
			Bukkit.getScheduler().runTask(plugin, () -> stripCarried(player));
		}
	}

	/** Closing the anvil hands its items back, so clean them first. */
	@EventHandler(priority = EventPriority.MONITOR)
	public void onClose(InventoryCloseEvent event) {
		Inventory top = event.getView().getTopInventory();
		if (!(top instanceof AnvilInventory anvil)) return;
		if (hasStandIn(anvil.getFirstItem())) anvil.setFirstItem(strip(anvil.getFirstItem().clone()));
		if (hasStandIn(anvil.getSecondItem())) anvil.setSecondItem(strip(anvil.getSecondItem().clone()));
		if (event.getPlayer() instanceof Player player) Bukkit.getScheduler().runTask(plugin, () -> stripCarried(player));
	}

	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onDrop(PlayerDropItemEvent event) {
		ItemStack item = event.getItemDrop().getItemStack();
		if (hasStandIn(item)) event.getItemDrop().setItemStack(strip(item.clone()));
	}

	/** Covers a crash or kick while a book was in the anvil. */
	@EventHandler
	public void onJoin(PlayerJoinEvent event) {
		stripCarried(event.getPlayer());
	}
}
