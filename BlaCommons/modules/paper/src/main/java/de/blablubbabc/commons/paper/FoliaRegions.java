package de.blablubbabc.commons.paper;

import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;
import org.checkerframework.checker.nullness.qual.Nullable;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;

/**
 * Thin wrappers around the region threading API that is provided by Paper and Folia servers.
 * <p>
 * This class is only supposed to be loaded on servers that tick their world regions in parallel.
 * <p>
 * The scheduling methods return a {@link Runnable} that cancels the scheduled task, or
 * <code>null</code> if the task could not be scheduled.
 */
public final class FoliaRegions {

	private static final long MILLIS_PER_TICK = 50L;
	private static final int TELEPORT_REGION_RADIUS_CHUNKS = 8;

	// Returns null if the task could not be scheduled.
	private static @Nullable Runnable canceller(@Nullable ScheduledTask task) {
		return (task == null) ? null : task::cancel;
	}

	public static boolean isServerStopping() {
		return Bukkit.isStopping();
	}

	public static boolean isOwnedByCurrentRegion(Entity entity) {
		return Bukkit.isOwnedByCurrentRegion(entity);
	}

	public static boolean isOwnedByCurrentRegion(World world, int chunkX, int chunkZ) {
		return Bukkit.isOwnedByCurrentRegion(world, chunkX, chunkZ);
	}

	public static @Nullable Runnable runGlobal(Plugin plugin, Runnable task, long delay) {
		return canceller(Bukkit.getGlobalRegionScheduler().runDelayed(
				plugin,
				scheduledTask -> task.run(),
				Math.max(1L, delay)
		));
	}

	public static @Nullable Runnable runGlobalTimer(
			Plugin plugin,
			Runnable task,
			long delay,
			long period
	) {
		return canceller(Bukkit.getGlobalRegionScheduler().runAtFixedRate(
				plugin,
				scheduledTask -> task.run(),
				Math.max(1L, delay),
				Math.max(1L, period)
		));
	}

	public static @Nullable Runnable runAtRegion(
			Plugin plugin,
			World world,
			int chunkX,
			int chunkZ,
			Runnable task,
			long delay
	) {
		return canceller(Bukkit.getRegionScheduler().runDelayed(
				plugin,
				world,
				chunkX,
				chunkZ,
				scheduledTask -> task.run(),
				Math.max(1L, delay)
		));
	}

	/**
	 * Unlike the other methods, this can also be used while the plugin is disabled.
	 */
	public static void executeAtRegion(
			Plugin plugin,
			World world,
			int chunkX,
			int chunkZ,
			Runnable task
	) {
		Bukkit.getRegionScheduler().execute(plugin, world, chunkX, chunkZ, task);
	}

	/**
	 * Returns <code>null</code> if the entity has already been removed.
	 */
	public static @Nullable Runnable runForEntity(
			Plugin plugin,
			Entity entity,
			Runnable task,
			long delay
	) {
		return canceller(entity.getScheduler().runDelayed(
				plugin,
				scheduledTask -> task.run(),
				null,
				Math.max(1L, delay)
		));
	}

	public static @Nullable Runnable runAsync(Plugin plugin, Runnable task, long delay) {
		if (delay <= 0L) {
			return canceller(Bukkit.getAsyncScheduler().runNow(
					plugin,
					scheduledTask -> task.run()
			));
		}

		return canceller(Bukkit.getAsyncScheduler().runDelayed(
				plugin,
				scheduledTask -> task.run(),
				delay * MILLIS_PER_TICK,
				TimeUnit.MILLISECONDS
		));
	}

	/**
	 * The thread on which the callback is invoked is not specified.
	 */
	public static void loadChunks(
			World world,
			int minChunkX,
			int minChunkZ,
			int maxChunkX,
			int maxChunkZ,
			Runnable callback
	) {
		world.getChunksAtAsync(minChunkX, minChunkZ, maxChunkX, maxChunkZ, false, callback);
	}

	/**
	 * The callback is invoked on the thread that ticks the destination, and receives whether the
	 * teleport was successful.
	 */
	public static void teleport(Entity entity, Location location, Consumer<Boolean> callback) {
		entity.teleportAsync(location).thenAccept(callback);
	}

	/**
	 * Teleports the entity within the region that is ticked by the current thread.
	 * <p>
	 * Returns <code>false</code> if the teleport is not possible.
	 */
	public static boolean teleportWithinRegion(Entity entity, Location location) {
		// The server only completes the teleport immediately if the region also ticks the
		// surrounding chunks of the destination. Otherwise, the entity would be removed from the
		// world until it is added to the region of the destination.
		if (!Bukkit.isOwnedByCurrentRegion(entity)
				|| entity.getWorld() != location.getWorld()
				|| !Bukkit.isOwnedByCurrentRegion(location, TELEPORT_REGION_RADIUS_CHUNKS)) {
			return false;
		}

		return entity.teleportAsync(location).getNow(false);
	}

	public static void cancelTasks(Plugin plugin) {
		Bukkit.getGlobalRegionScheduler().cancelTasks(plugin);
		Bukkit.getAsyncScheduler().cancelTasks(plugin);
	}

	private FoliaRegions() {
	}
}
