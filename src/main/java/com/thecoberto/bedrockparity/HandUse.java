package com.thecoberto.bedrockparity;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

/**
 * Hands the server the same "use item" packets a Java client sends for its off-hand. The Bukkit API
 * has no way to do that, so this uses the server's own classes. The constructor throws if a
 * Minecraft update has changed them.
 */
final class HandUse {
	/** Item parts that give an item a use without a class of its own, on the versions that have them. */
	private static final String[] USE_COMPONENTS =
			{"FOOD", "CONSUMABLE", "EQUIPPABLE", "BLOCKS_ATTACKS", "KINETIC_WEAPON"};

	private final Class<?> itemClass = nms("world.item.Item");
	private final Object offHand = nms("world.InteractionHand").getField("OFF_HAND").get(null);
	private final Method use;
	private final Method useOn;
	private final Method hasComponent;
	private final Method getItem;
	private final List<Object> useComponents = new ArrayList<>();
	private final Constructor<?> usePacket;
	private final Constructor<?> useOnPacket;
	private final Constructor<?> hitResult;
	private final Constructor<?> vec3;
	private final Constructor<?> blockPos;
	private final Class<?> direction = nms("core.Direction");
	private final Field connection;
	private final Method handleUse;
	private final Method handleUseOn;

	HandUse() throws ReflectiveOperationException {
		Class<?> hand = nms("world.InteractionHand");
		Class<?> stack = nms("world.item.ItemStack");
		use = itemClass.getMethod("use", nms("world.level.Level"), nms("world.entity.player.Player"), hand);
		useOn = itemClass.getMethod("useOn", nms("world.item.context.UseOnContext"));
		hasComponent = stack.getMethod("has", nms("core.component.DataComponentType"));
		getItem = stack.getMethod("getItem");
		for (String name : USE_COMPONENTS) {
			try {
				useComponents.add(nms("core.component.DataComponents").getField(name).get(null));
			} catch (NoSuchFieldException e) {
				// This version doesn't have it
			}
		}
		Class<?> vec3Class = nms("world.phys.Vec3");
		Class<?> posClass = nms("core.BlockPos");
		Class<?> hitClass = nms("world.phys.BlockHitResult");
		Class<?> usePacketClass = nms("network.protocol.game.ServerboundUseItemPacket");
		Class<?> useOnPacketClass = nms("network.protocol.game.ServerboundUseItemOnPacket");
		vec3 = vec3Class.getConstructor(double.class, double.class, double.class);
		blockPos = posClass.getConstructor(int.class, int.class, int.class);
		hitResult = hitClass.getConstructor(vec3Class, direction, posClass, boolean.class);
		usePacket = usePacketClass.getConstructor(hand, int.class, float.class, float.class);
		useOnPacket = useOnPacketClass.getConstructor(hand, hitClass, int.class);
		connection = nms("server.level.ServerPlayer").getField("connection");
		handleUse = connection.getType().getMethod("handleUseItem", usePacketClass);
		handleUseOn = connection.getType().getMethod("handleUseItemOn", useOnPacketClass);
	}

	private static Class<?> nms(String name) throws ClassNotFoundException {
		return Class.forName("net.minecraft." + name);
	}

	/** Uses the off-hand item where the player is looking. */
	void use(Player player) throws ReflectiveOperationException {
		handleUse.invoke(connection(player), usePacket.newInstance(offHand, 0,
				player.getLocation().getYaw(), player.getLocation().getPitch()));
	}

	/** Uses the off-hand item on a block. The position is relative to the block; null is its middle. */
	void useOn(Player player, Block block, BlockFace face, Vector position) throws ReflectiveOperationException {
		Vector at = position == null ? new Vector(0.5, 0.5, 0.5) : position;
		Object pos = blockPos.newInstance(block.getX(), block.getY(), block.getZ());
		Object point = vec3.newInstance(block.getX() + at.getX(), block.getY() + at.getY(), block.getZ() + at.getZ());
		Object side = direction.getField(face.name()).get(null);
		handleUseOn.invoke(connection(player),
				useOnPacket.newInstance(offHand, hitResult.newInstance(point, side, pos, false), 0));
	}

	/** Whether the item does something when used in the air. When unsure, says it does. */
	boolean hasUse(ItemStack item) {
		try {
			Object stack = unwrap(item);
			for (Object component : useComponents) {
				if ((boolean) hasComponent.invoke(stack, component)) {
					return true;
				}
			}
			return overrides(stack, use);
		} catch (ReflectiveOperationException e) {
			return true;
		}
	}

	/** Whether the item does something when used on some or all blocks. */
	boolean hasUseOnBlock(ItemStack item) {
		try {
			return overrides(unwrap(item), useOn);
		} catch (ReflectiveOperationException e) {
			return true;
		}
	}

	private boolean overrides(Object stack, Method method) throws ReflectiveOperationException {
		return getItem.invoke(stack).getClass().getMethod(method.getName(), method.getParameterTypes())
				.getDeclaringClass() != itemClass;
	}

	private static Object unwrap(ItemStack item) throws ReflectiveOperationException {
		return Class.forName("org.bukkit.craftbukkit.inventory.CraftItemStack")
				.getMethod("asNMSCopy", ItemStack.class).invoke(null, item);
	}

	private Object connection(Player player) throws IllegalAccessException, NoSuchMethodException, InvocationTargetException {
		return connection.get(player.getClass().getMethod("getHandle").invoke(player));
	}
}
