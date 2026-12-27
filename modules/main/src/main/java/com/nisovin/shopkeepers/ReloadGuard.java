package com.nisovin.shopkeepers;

import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.plugin.Plugin;

import de.blablubbabc.commons.util.bukkit.EventUtils;
import de.blablubbabc.commons.util.bukkit.Unguarded;

/**
 * Blocks interactions while the plugin is being reloaded on a regionized server.
 * <p>
 * Our event handlers are not registered during a reload. On other servers, this is not an issue,
 * because no events can occur in the meantime. However, on regionized servers, the other regions
 * continue to be ticked.
 */
class ReloadGuard implements Listener {

	private final Plugin plugin;

	ReloadGuard(Plugin plugin) {
		this.plugin = plugin;
	}

	void register() {
		EventUtils.registerEvents(this, plugin);
	}

	void unregister() {
		HandlerList.unregisterAll(this);
	}

	private void cancel(Cancellable event) {
		event.setCancelled(true);
	}

	@EventHandler(priority = EventPriority.LOWEST)
	@Unguarded
	void onBlockBreak(BlockBreakEvent event) {
		this.cancel(event);
	}

	@EventHandler(priority = EventPriority.LOWEST)
	@Unguarded
	void onBlockExplode(BlockExplodeEvent event) {
		this.cancel(event);
	}

	@EventHandler(priority = EventPriority.LOWEST)
	@Unguarded
	void onEntityExplode(EntityExplodeEvent event) {
		this.cancel(event);
	}

	@EventHandler(priority = EventPriority.LOWEST)
	@Unguarded
	void onPistonExtend(BlockPistonExtendEvent event) {
		this.cancel(event);
	}

	@EventHandler(priority = EventPriority.LOWEST)
	@Unguarded
	void onPistonRetract(BlockPistonRetractEvent event) {
		this.cancel(event);
	}

	@EventHandler(priority = EventPriority.LOWEST)
	@Unguarded
	void onEntityDamage(EntityDamageEvent event) {
		this.cancel(event);
	}

	@EventHandler(priority = EventPriority.LOWEST)
	@Unguarded
	void onInventoryMoveItem(InventoryMoveItemEvent event) {
		this.cancel(event);
	}

	@EventHandler(priority = EventPriority.LOWEST)
	@Unguarded
	void onInventoryOpen(InventoryOpenEvent event) {
		this.cancel(event);
	}

	@EventHandler(priority = EventPriority.LOWEST)
	@Unguarded
	void onInventoryClick(InventoryClickEvent event) {
		this.cancel(event);
	}

	@EventHandler(priority = EventPriority.LOWEST)
	@Unguarded
	void onInventoryDrag(InventoryDragEvent event) {
		this.cancel(event);
	}

	@EventHandler(priority = EventPriority.LOWEST)
	@Unguarded
	void onPlayerInteract(PlayerInteractEvent event) {
		this.cancel(event);
	}

	@EventHandler(priority = EventPriority.LOWEST)
	@Unguarded
	void onPlayerInteractEntity(PlayerInteractEntityEvent event) {
		this.cancel(event);
	}

	@EventHandler(priority = EventPriority.LOWEST)
	@Unguarded
	void onPlayerInteractAtEntity(PlayerInteractAtEntityEvent event) {
		this.cancel(event);
	}
}
