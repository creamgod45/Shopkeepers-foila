package com.nisovin.shopkeepers.shopkeeper.teleporting;

import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.checkerframework.checker.nullness.qual.Nullable;

import com.nisovin.shopkeepers.SKShopkeepersPlugin;
import com.nisovin.shopkeepers.api.shopkeeper.Shopkeeper;
import com.nisovin.shopkeepers.lang.Messages;
import com.nisovin.shopkeepers.util.bukkit.SKTextUtils;

import de.blablubbabc.commons.text.util.TextHelpers;
import de.blablubbabc.commons.util.bukkit.RegionThreading;
import de.blablubbabc.commons.util.bukkit.TeleportHelper;
import de.blablubbabc.commons.util.java.Unsafe;

/**
 * Helper for teleporting players to shopkeepers.
 */
public final class ShopkeeperTeleporter {

	private static final double TELEPORT_DISTANCE = 2.0D;
	private static final TeleportHelper TELEPORT_HELPER = TeleportHelper.DEFAULT;

	/**
	 * Teleports the given player to the given shopkeeper.
	 * <p>
	 * On {@link RegionThreading#isRegionized() regionized servers}, the teleport is completed at a
	 * later point in time.
	 * 
	 * @param player
	 *            the player, not <code>null</code>
	 * @param shopkeeper
	 *            the shopkeeper, not <code>null</code>
	 * @param force
	 *            <code>true</code> to teleport the player even if no safe location is found
	 * @param sender
	 *            the command sender to inform about the result, can be <code>null</code>
	 */
	public static void teleport(Player player, Shopkeeper shopkeeper, boolean force, @Nullable CommandSender sender) {
		if (shopkeeper.isVirtual()) {
			if (sender != null) {
				TextHelpers.sendMessage(sender, Messages.teleportVirtualShopkeeper);
			}
			return;
		}

		var shopObject = shopkeeper.getShopObject();
		@Nullable Location shopkeeperLocation = shopObject.getLocation();
		if (shopkeeperLocation == null) {
			shopkeeperLocation = shopkeeper.getLocation();

			if (shopkeeperLocation == null) {
				if (sender != null) {
					TextHelpers.sendMessage(sender, Messages.teleportShopkeeperWorldNotLoaded);
				}
				return;
			}
		}
		assert shopkeeperLocation != null;

		// The search for a safe location has to be run by the region of the shopkeeper:
		final Location finalShopkeeperLocation = shopkeeperLocation;
		RegionThreading.loadChunkAndRun(
				SKShopkeepersPlugin.getInstance(),
				Unsafe.assertNonNull(shopkeeperLocation.getWorld()),
				shopkeeperLocation.getBlockX() >> 4,
				shopkeeperLocation.getBlockZ() >> 4,
				() -> teleport(player, shopkeeper, finalShopkeeperLocation, force, sender)
		);
	}

	private static void teleport(
			Player player,
			Shopkeeper shopkeeper,
			Location shopkeeperLocation,
			boolean force,
			@Nullable CommandSender sender
	) {
		// Teleport the player a few blocks in front of the shopkeeper:
		shopkeeperLocation.setYaw(shopkeeper.getYaw());
		shopkeeperLocation.setPitch(0);
		Location destination = shopkeeperLocation.clone()
				.add(shopkeeperLocation.getDirection().multiply(TELEPORT_DISTANCE));

		final int shopOffsetX = shopkeeperLocation.getBlockX() - destination.getBlockX();
		final int shopOffsetZ = shopkeeperLocation.getBlockZ() - destination.getBlockZ();

		@Nullable Location teleportLocation = TELEPORT_HELPER.findSafeDestination(
				destination,
				player,
				// Skip the shopkeeper's location: If the shopkeeper is surrounded by blocks, this
				// can trap the player because the shopkeeper cannot be damaged and its bounding box
				// can prevent the player from breaking any of the surrounding blocks.
				// If the force parameter is used, we check the shopkeeper's location last but still
				// allow to teleport.
				offset -> offset.getX() == shopOffsetX && offset.getZ() == shopOffsetZ ? force
						? 1 : Integer.MAX_VALUE
						: 0
		);
		if (teleportLocation == null) {
			if (!force) {
				if (sender != null) {
					TextHelpers.sendMessage(sender, Messages.teleportNoSafeLocationFound);
				}
				return;
			}

			// Force: Teleport to the shopkeeper's location, even if it is unsafe.
			teleportLocation = shopkeeperLocation;
		}
		assert teleportLocation != null;

		// Let the player face the shopkeeper:
		// Ignoring pitch for now: This would require taking the shopkeeper's (eye) height into
		// account, for all types of shopkeepers.
		var teleportPlayerEyeLocationVector = teleportLocation.toVector();
		teleportPlayerEyeLocationVector.setY(teleportPlayerEyeLocationVector.getY() + player.getEyeHeight(true));
		teleportLocation.setDirection(shopkeeperLocation.toVector().subtract(teleportPlayerEyeLocationVector));
		teleportLocation.setPitch(0);

		RegionThreading.teleport(player, teleportLocation, success -> {
			if (sender == null) return;

			if (!success) {
				TextHelpers.sendMessage(sender, Messages.teleportFailed);
				return;
			}

			TextHelpers.sendMessage(sender, Messages.teleportSuccess,
					"player", TextHelpers.getPlayerText(player),
					"shop", SKTextUtils.getShopText(shopkeeper)
			);
		});
	}

	private ShopkeeperTeleporter() {
	}
}
