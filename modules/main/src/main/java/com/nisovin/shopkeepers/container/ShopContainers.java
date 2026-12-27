package com.nisovin.shopkeepers.container;

import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.inventory.Inventory;

import com.nisovin.shopkeepers.api.shopkeeper.container.ShopContainer;
import com.nisovin.shopkeepers.api.shopkeeper.player.PlayerShopkeeper;

import de.blablubbabc.commons.util.bukkit.RegionThreading;
import de.blablubbabc.commons.util.inventory.ItemUtils;
import de.blablubbabc.commons.util.java.Validate;

/**
 * Utilities related to shop containers.
 */
public class ShopContainers {

	private ShopContainers() {
	}

	/**
	 * Checks if the given material is a supported shop container.
	 * 
	 * @param material
	 *            the material
	 * @return <code>true</code> if the material is a supported shop container
	 */
	public static boolean isSupportedContainer(Material material) {
		return ItemUtils.isChest(material)
				|| material == Material.BARREL
				|| ItemUtils.isShulkerBox(material);
	}

	/**
	 * Checks if the given container can be accessed from the current thread.
	 * <p>
	 * This always returns <code>true</code> if the server is not
	 * {@link RegionThreading#isRegionized() regionized}. Otherwise, this returns <code>false</code>
	 * if the container is located in another region, in which case we don't know whether the
	 * container is still valid.
	 * 
	 * @param container
	 *            the container, not <code>null</code>
	 * @return <code>true</code> if the container can be accessed from the current thread
	 */
	public static boolean isAccessible(ShopContainer container) {
		if (!RegionThreading.isRegionized()) return true;

		Block block = container.getBlock();
		return block == null || RegionThreading.isOwned(block);
	}

	/**
	 * Checks if all containers of the given shopkeeper can be accessed from the current thread.
	 * 
	 * @param shopkeeper
	 *            the shopkeeper, not <code>null</code>
	 * @return <code>true</code> if all containers can be accessed from the current thread
	 * @see #isAccessible(ShopContainer)
	 */
	public static boolean areAllAccessible(PlayerShopkeeper shopkeeper) {
		if (!RegionThreading.isRegionized()) return true;

		return shopkeeper.getContainers().stream().allMatch(ShopContainers::isAccessible);
	}

	/**
	 * Gets the {@link Inventory} of a supported type of shop container block.
	 * <p>
	 * For double chests this returns the complete double chest inventory.
	 * <p>
	 * The returned inventory is directly backed by the container in the world and any changes to
	 * the inventory are therefore directly reflected.
	 * 
	 * @param containerBlock
	 *            the container block
	 * @return the inventory, not <code>null</code>
	 */
	public static Inventory getInventory(Block containerBlock) {
		Validate.notNull(containerBlock, "containerBlock is null");
		Validate.isTrue(isSupportedContainer(containerBlock.getType()),
				() -> "containerBlock is of unsupported type: " + containerBlock.getType());
		BlockState state = containerBlock.getState();
		assert state instanceof Container;
		Container container = (Container) state;
		// Note: For double chests this returns the complete double chest inventory.
		return container.getInventory(); // Not null
	}
}
