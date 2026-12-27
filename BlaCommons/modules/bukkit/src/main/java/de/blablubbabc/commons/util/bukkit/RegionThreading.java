package de.blablubbabc.commons.util.bukkit;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.checkerframework.checker.nullness.qual.Nullable;

import de.blablubbabc.commons.logging.Log;
import de.blablubbabc.commons.paper.FoliaRegions;
import de.blablubbabc.commons.util.java.Validate;

/**
 * Utilities to support servers that tick the regions of their worlds in parallel (Folia).
 * <p>
 * There is no main thread on these servers. The plugin is instead subject to the following two
 * rules, which this class provides the utilities for:
 * <ul>
 * <li>Entities, blocks, and chunks can only be accessed from the thread that currently ticks the
 * region they are located in: See {@link #isOwned(Entity)} and the methods to schedule tasks for
 * specific regions and entities.
 * <li>The state of the plugin itself is guarded by a single plugin-wide lock: See
 * {@link #run(Runnable)}. The lock is held whenever the plugin is invoked by the server, i.e. by
 * its event handlers, commands, and scheduled tasks. "Being on the main thread" is therefore
 * equivalent to being on a tick thread that holds this lock.
 * </ul>
 * <p>
 * To avoid deadlocks, code that holds the lock must never wait for another tick thread.
 * <p>
 * On all other servers, there is no lock, everything is owned by the main thread, and all tasks are
 * run by the Bukkit scheduler.
 */
public final class RegionThreading {

	// A lock that cannot be acquired for this long indicates a deadlock, e.g. because of another
	// plugin that blocks while it is invoked by one of our events:
	private static final long LOCK_TIMEOUT_SECONDS = 10L;
	private static final int DETACHED_ATTEMPTS = 20;

	// Provides access to the lock's owner for error messages:
	private static final class PluginLock extends ReentrantLock {

		private static final long serialVersionUID = 1L;

		@Nullable
		Thread owner() {
			return this.getOwner();
		}
	}

	/**
	 * A scheduled task that is skipped if it is cancelled after it has already been started by the
	 * server, but is still waiting for the lock.
	 */
	private static final class GuardedTask implements BukkitTask, Runnable {

		// Negative ids, to not be mistaken for ids of the Bukkit scheduler:
		private static final AtomicInteger nextTaskId = new AtomicInteger(-2);

		private final int taskId = nextTaskId.getAndDecrement();
		private final Plugin plugin;
		private final Runnable task;
		private final boolean sync;
		private final int taskGeneration = generation;
		private volatile boolean cancelled = false;
		private volatile @Nullable Runnable canceller = null;

		GuardedTask(Plugin plugin, Runnable task, boolean sync) {
			this.plugin = plugin;
			this.task = task;
			this.sync = sync;
		}

		@Nullable
		BukkitTask scheduled(@Nullable Runnable canceller) {
			if (canceller == null) {
				return null;
			}

			this.canceller = canceller;
			if (cancelled) {
				canceller.run();
			}
			return this;
		}

		@Override
		public void run() {
			if (!sync) {
				activeAsyncTasks.incrementAndGet();
				try {
					if (!this.isCancelled()) {
						task.run();
					}
				} finally {
					activeAsyncTasks.decrementAndGet();
				}
				return;
			}

			if (this.isCancelled()) {
				return;
			}

			RegionThreading.run(() -> {
				// Check again: The task might have been cancelled while we waited for the lock.
				if (!this.isCancelled()) {
					task.run();
				}
			});
		}

		@Override
		public int getTaskId() {
			return taskId;
		}

		@Override
		public Plugin getOwner() {
			return plugin;
		}

		@Override
		public boolean isSync() {
			return sync;
		}

		@Override
		public boolean isCancelled() {
			if (!cancelled && taskGeneration != generation) {
				this.cancel();
			}
			return cancelled;
		}

		@Override
		public void cancel() {
			cancelled = true;
			var canceller = this.canceller;
			if (canceller != null) {
				canceller.run();
			}
		}
	}

	private static final boolean REGIONIZED;

	static {
		boolean regionized;
		try {
			Class.forName("io.papermc.paper.threadedregions.RegionizedServer");
			regionized = true;
		} catch (ClassNotFoundException e) {
			regionized = false;
		}
		REGIONIZED = regionized;
	}

	private static final PluginLock lock = new PluginLock();
	private static final AtomicInteger activeAsyncTasks = new AtomicInteger(0);
	// Increased to cancel all previously scheduled tasks:
	private static volatile int generation = 0;

	/**
	 * Checks if the server ticks the regions of its worlds in parallel.
	 * 
	 * @return <code>true</code> on Folia servers
	 */
	public static boolean isRegionized() {
		return REGIONIZED;
	}

	/**
	 * Checks if the server is regionized and currently shutting down.
	 * <p>
	 * The regions are no longer ticked then: Entities and blocks should no longer be modified, and
	 * tasks are no longer run.
	 * 
	 * @return <code>true</code> if the regionized server is shutting down
	 */
	public static boolean isRegionizedShutdown() {
		return REGIONIZED && FoliaRegions.isServerStopping();
	}

	// LOCK

	/**
	 * Checks if the current thread is allowed to access the state of the plugin.
	 * 
	 * @return <code>true</code> if the server is not regionized or if the current thread holds the
	 *         lock
	 */
	public static boolean isLockHeld() {
		return !REGIONIZED || lock.isHeldByCurrentThread();
	}

	/**
	 * Acquires the plugin lock. Has to be followed by a call to {@link #unlock()}.
	 * 
	 * @throws IllegalStateException
	 *             if the lock cannot be acquired in time
	 */
	static void lock() {
		if (!REGIONIZED) {
			return;
		}

		if (lock.isHeldByCurrentThread()) {
			lock.lock();
			return;
		}

		boolean interrupted = false;
		try {
			long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(LOCK_TIMEOUT_SECONDS);
			while (true) {
				try {
					if (lock.tryLock(deadline - System.nanoTime(), TimeUnit.NANOSECONDS)) {
						return;
					}
					break;
				} catch (InterruptedException e) {
					interrupted = true;
				}
			}
		} finally {
			if (interrupted) {
				Thread.currentThread().interrupt();
			}
		}

		var exception = new IllegalStateException("Could not acquire the plugin lock within "
				+ LOCK_TIMEOUT_SECONDS + " seconds!");
		var owner = lock.owner();
		if (owner != null) {
			var ownerTrace = new Throwable("The plugin lock is held by thread '" + owner.getName()
					+ "'");
			ownerTrace.setStackTrace(owner.getStackTrace());
			exception.addSuppressed(ownerTrace);
		}
		throw exception;
	}

	static void unlock() {
		if (REGIONIZED) {
			lock.unlock();
		}
	}

	/**
	 * Runs the given task while holding the plugin lock.
	 * 
	 * @param task
	 *            the task, not <code>null</code>
	 * @throws IllegalStateException
	 *             if the lock cannot be acquired in time
	 */
	public static void run(Runnable task) {
		lock();
		try {
			task.run();
		} finally {
			unlock();
		}
	}

	/**
	 * Runs the given task while holding the plugin lock.
	 * 
	 * @param <T>
	 *            the type of the result
	 * @param task
	 *            the task, not <code>null</code>
	 * @return the result
	 * @throws IllegalStateException
	 *             if the lock cannot be acquired in time
	 */
	public static <T> T call(Supplier<T> task) {
		lock();
		try {
			return task.get();
		} finally {
			unlock();
		}
	}

	// OWNERSHIP

	/**
	 * Checks if the given entity can be accessed from the current thread.
	 * 
	 * @param entity
	 *            the entity, not <code>null</code>
	 * @return <code>true</code> if the server is not regionized or if the current thread ticks the
	 *         region of the entity
	 */
	public static boolean isOwned(Entity entity) {
		return !REGIONIZED || FoliaRegions.isOwnedByCurrentRegion(entity);
	}

	/**
	 * Checks if the given chunk can be accessed from the current thread.
	 * 
	 * @param world
	 *            the world, not <code>null</code>
	 * @param chunkX
	 *            the chunk's x coordinate
	 * @param chunkZ
	 *            the chunk's z coordinate
	 * @return <code>true</code> if the server is not regionized or if the current thread ticks the
	 *         region of the chunk
	 */
	public static boolean isOwned(World world, int chunkX, int chunkZ) {
		return !REGIONIZED || FoliaRegions.isOwnedByCurrentRegion(world, chunkX, chunkZ);
	}

	/**
	 * Checks if the given location can be accessed from the current thread.
	 * 
	 * @param location
	 *            the location, not <code>null</code>
	 * @return <code>true</code> if the server is not regionized or if the current thread ticks the
	 *         region of the location
	 * @see #isOwned(World, int, int)
	 */
	public static boolean isOwned(Location location) {
		if (!REGIONIZED) {
			return true;
		}

		var world = location.getWorld();
		return world != null
				&& isOwned(world, location.getBlockX() >> 4, location.getBlockZ() >> 4);
	}

	/**
	 * Checks if the given block can be accessed from the current thread.
	 * 
	 * @param block
	 *            the block, not <code>null</code>
	 * @return <code>true</code> if the server is not regionized or if the current thread ticks the
	 *         region of the block
	 * @see #isOwned(World, int, int)
	 */
	public static boolean isOwned(Block block) {
		return !REGIONIZED || isOwned(block.getWorld(), block.getX() >> 4, block.getZ() >> 4);
	}

	// TASKS

	private interface TaskScheduler {

		// Returns a Runnable that cancels the task, or null if the task was not scheduled.
		@Nullable
		Runnable schedule(Runnable task);
	}

	private static @Nullable BukkitTask schedule(
			Plugin plugin,
			Runnable task,
			boolean sync,
			TaskScheduler scheduler
	) {
		Validate.notNull(plugin, "plugin is null");
		Validate.notNull(task, "task is null");
		// Tasks can only be registered while enabled:
		if (!plugin.isEnabled()) {
			return null;
		}

		var guardedTask = new GuardedTask(plugin, task, sync);
		try {
			return guardedTask.scheduled(scheduler.schedule(guardedTask));
		} catch (IllegalPluginAccessException e) {
			// Couldn't register task: The plugin got disabled just now.
			return null;
		}
	}

	private static @Nullable BukkitTask scheduleBukkitTask(
			Plugin plugin,
			Runnable task,
			long delay
	) {
		Validate.notNull(plugin, "plugin is null");
		Validate.notNull(task, "task is null");
		if (!plugin.isEnabled()) {
			return null;
		}

		try {
			return Bukkit.getScheduler().runTaskLater(plugin, task, delay);
		} catch (IllegalPluginAccessException e) {
			// Couldn't register task: The plugin got disabled just now.
			return null;
		}
	}

	/**
	 * Schedules a task that does not access any entities, blocks, or chunks.
	 * 
	 * @param plugin
	 *            the plugin, not <code>null</code>
	 * @param task
	 *            the task, not <code>null</code>
	 * @param delay
	 *            the delay in ticks
	 * @return the scheduled task, or <code>null</code> if the plugin is disabled
	 */
	public static @Nullable BukkitTask runGlobal(Plugin plugin, Runnable task, long delay) {
		if (!REGIONIZED) {
			return scheduleBukkitTask(plugin, task, delay);
		}
		return schedule(plugin, task, true, guardedTask -> {
			return FoliaRegions.runGlobal(plugin, guardedTask, delay);
		});
	}

	/**
	 * Schedules a repeating task that does not access any entities, blocks, or chunks.
	 * 
	 * @param plugin
	 *            the plugin, not <code>null</code>
	 * @param task
	 *            the task, not <code>null</code>
	 * @param delay
	 *            the initial delay in ticks
	 * @param period
	 *            the period in ticks
	 * @return the scheduled task, or <code>null</code> if the plugin is disabled
	 */
	public static @Nullable BukkitTask runGlobalTimer(
			Plugin plugin,
			Runnable task,
			long delay,
			long period
	) {
		if (!REGIONIZED) {
			return Bukkit.getScheduler().runTaskTimer(plugin, task, delay, period);
		}
		return schedule(plugin, task, true, guardedTask -> {
			return FoliaRegions.runGlobalTimer(plugin, guardedTask, delay, period);
		});
	}

	/**
	 * Runs a task on the next tick, without holding the plugin lock.
	 * <p>
	 * This is meant for invocations of other plugins, for example when dispatching commands as the
	 * console, which is only allowed from the global region.
	 * 
	 * @param plugin
	 *            the plugin, not <code>null</code>
	 * @param task
	 *            the task, not <code>null</code>
	 */
	public static void runGlobalUnlocked(Plugin plugin, Runnable task) {
		if (!plugin.isEnabled()) {
			return;
		}
		if (!REGIONIZED) {
			Bukkit.getScheduler().runTask(plugin, task);
			return;
		}
		FoliaRegions.runGlobal(plugin, task, 1L);
	}

	/**
	 * Schedules a task that accesses the given chunk and the entities inside it.
	 * <p>
	 * This does not ensure that the chunk is loaded when the task is run.
	 * 
	 * @param plugin
	 *            the plugin, not <code>null</code>
	 * @param world
	 *            the world, not <code>null</code>
	 * @param chunkX
	 *            the chunk's x coordinate
	 * @param chunkZ
	 *            the chunk's z coordinate
	 * @param task
	 *            the task, not <code>null</code>
	 * @param delay
	 *            the delay in ticks
	 * @return the scheduled task, or <code>null</code> if the plugin is disabled
	 */
	public static @Nullable BukkitTask runAtChunk(
			Plugin plugin,
			World world,
			int chunkX,
			int chunkZ,
			Runnable task,
			long delay
	) {
		if (!REGIONIZED) {
			return scheduleBukkitTask(plugin, task, delay);
		}
		return schedule(plugin, task, true, guardedTask -> {
			return FoliaRegions.runAtRegion(plugin, world, chunkX, chunkZ, guardedTask, delay);
		});
	}

	/**
	 * Schedules a task that accesses the given entity.
	 * <p>
	 * The task is not run if the entity is removed in the meantime.
	 * 
	 * @param plugin
	 *            the plugin, not <code>null</code>
	 * @param entity
	 *            the entity, not <code>null</code>
	 * @param task
	 *            the task, not <code>null</code>
	 * @param delay
	 *            the delay in ticks
	 * @return the scheduled task, or <code>null</code> if the plugin is disabled or if the entity
	 *         has already been removed
	 */
	public static @Nullable BukkitTask runForEntity(
			Plugin plugin,
			Entity entity,
			Runnable task,
			long delay
	) {
		if (!REGIONIZED) {
			return scheduleBukkitTask(plugin, task, delay);
		}
		return schedule(plugin, task, true, guardedTask -> {
			return FoliaRegions.runForEntity(plugin, entity, guardedTask, delay);
		});
	}

	/**
	 * Runs the given task immediately if the given entity can be accessed from the current thread,
	 * or otherwise as soon as possible.
	 * 
	 * @param plugin
	 *            the plugin, not <code>null</code>
	 * @param entity
	 *            the entity, not <code>null</code>
	 * @param task
	 *            the task, not <code>null</code>
	 */
	public static void executeForEntity(Plugin plugin, Entity entity, Runnable task) {
		if (isOwned(entity)) {
			run(task);
		} else {
			runForEntity(plugin, entity, task, 1L);
		}
	}

	/**
	 * Runs the given task immediately if the given chunk can be accessed from the current thread,
	 * or otherwise as soon as possible.
	 * <p>
	 * The task is omitted if the chunk is not loaded.
	 * 
	 * @param plugin
	 *            the plugin, not <code>null</code>
	 * @param world
	 *            the world, not <code>null</code>
	 * @param chunkX
	 *            the chunk's x coordinate
	 * @param chunkZ
	 *            the chunk's z coordinate
	 * @param task
	 *            the task, not <code>null</code>
	 */
	public static void executeAtLoadedChunk(
			Plugin plugin,
			World world,
			int chunkX,
			int chunkZ,
			Runnable task
	) {
		if (!world.isChunkLoaded(chunkX, chunkZ)) {
			return;
		}
		if (isOwned(world, chunkX, chunkZ)) {
			run(task);
		} else {
			runAtChunk(plugin, world, chunkX, chunkZ, () -> {
				if (world.isChunkLoaded(chunkX, chunkZ)) {
					task.run();
				}
			}, 1L);
		}
	}

	/**
	 * Runs a task that accesses the given chunk and its adjacent chunks, and loads these chunks if
	 * required.
	 * <p>
	 * On non-regionized servers, the task is run immediately and the chunks are loaded once they are
	 * accessed. Otherwise, the task is run once the chunks have been loaded.
	 * 
	 * @param plugin
	 *            the plugin, not <code>null</code>
	 * @param world
	 *            the world, not <code>null</code>
	 * @param chunkX
	 *            the chunk's x coordinate
	 * @param chunkZ
	 *            the chunk's z coordinate
	 * @param task
	 *            the task, not <code>null</code>
	 */
	public static void loadChunkAndRun(
			Plugin plugin,
			World world,
			int chunkX,
			int chunkZ,
			Runnable task
	) {
		if (!REGIONIZED) {
			task.run();
			return;
		}

		FoliaRegions.loadChunks(
				world,
				chunkX - 1,
				chunkZ - 1,
				chunkX + 1,
				chunkZ + 1,
				() -> {
					if (plugin.isEnabled()) {
						runAtChunk(plugin, world, chunkX, chunkZ, task, 1L);
					}
				}
		);
	}

	/**
	 * Runs a cleanup task for the given entity: Immediately if the entity can be accessed from the
	 * current thread, or otherwise as soon as possible.
	 * <p>
	 * Unlike the other tasks, cleanup tasks are also run if the plugin is disabled in the meantime
	 * and are not affected by {@link #cancelTasks(Plugin)}. They must therefore not rely on any
	 * plugin state. If the server is shutting down, the task is omitted.
	 * 
	 * @param plugin
	 *            the plugin, not <code>null</code>
	 * @param entity
	 *            the entity, not <code>null</code>
	 * @param task
	 *            the task, not <code>null</code>
	 */
	public static void cleanUpEntity(Plugin plugin, Entity entity, Runnable task) {
		cleanUpEntity(plugin, entity, task, DETACHED_ATTEMPTS);
	}

	private static void cleanUpEntity(
			Plugin plugin,
			Entity entity,
			Runnable task,
			int remainingAttempts
	) {
		if (!REGIONIZED) {
			task.run();
			return;
		}
		if (FoliaRegions.isServerStopping()) {
			return;
		}
		if (isOwned(entity)) {
			task.run();
			return;
		}
		if (remainingAttempts <= 0) {
			Log.debug(() -> "Omitted the cleanup of entity " + entity.getUniqueId());
			return;
		}

		// The entity scheduler does not run tasks for disabled plugins:
		var location = entity.getLocation();
		cleanUpAt(plugin, location, () -> {
			// The entity might have moved to another region in the meantime:
			cleanUpEntity(plugin, entity, task, remainingAttempts - 1);
		});
	}

	/**
	 * Similar to {@link #cleanUpEntity(Plugin, Entity, Runnable)}, but for the given location.
	 * <p>
	 * The task is omitted if the chunk is not loaded.
	 * 
	 * @param plugin
	 *            the plugin, not <code>null</code>
	 * @param location
	 *            the location, not <code>null</code>
	 * @param task
	 *            the task, not <code>null</code>
	 */
	public static void cleanUpAt(Plugin plugin, Location location, Runnable task) {
		if (!REGIONIZED) {
			task.run();
			return;
		}
		if (FoliaRegions.isServerStopping()) {
			return;
		}

		var world = location.getWorld();
		var chunkX = location.getBlockX() >> 4;
		var chunkZ = location.getBlockZ() >> 4;
		if (world == null || !world.isChunkLoaded(chunkX, chunkZ)) {
			return;
		}
		if (isOwned(world, chunkX, chunkZ)) {
			task.run();
			return;
		}

		FoliaRegions.executeAtRegion(plugin, world, chunkX, chunkZ, () -> {
			if (world.isChunkLoaded(chunkX, chunkZ)) {
				task.run();
			}
		});
	}

	/**
	 * Teleports the given player to the given location.
	 * <p>
	 * On regionized servers, the teleport is completed at a later point in time.
	 * 
	 * @param player
	 *            the player, not <code>null</code>
	 * @param location
	 *            the location, not <code>null</code>
	 * @param callback
	 *            invoked with the result of the teleport, on the thread that ticks the player, not
	 *            <code>null</code>
	 */
	public static void teleport(Player player, Location location, Consumer<Boolean> callback) {
		if (!REGIONIZED) {
			callback.accept(player.teleport(location));
			return;
		}

		FoliaRegions.teleport(player, location, result -> run(() -> callback.accept(result)));
	}

	/**
	 * Schedules an asynchronous task.
	 * <p>
	 * The plugin lock is not held while the task is run.
	 * 
	 * @param plugin
	 *            the plugin, not <code>null</code>
	 * @param task
	 *            the task, not <code>null</code>
	 * @param delay
	 *            the delay in ticks
	 * @return the scheduled task, or <code>null</code> if the plugin is disabled
	 */
	public static @Nullable BukkitTask runAsync(Plugin plugin, Runnable task, long delay) {
		if (REGIONIZED) {
			return schedule(plugin, task, false, guardedTask -> {
				return FoliaRegions.runAsync(plugin, guardedTask, delay);
			});
		}

		Validate.notNull(plugin, "plugin is null");
		Validate.notNull(task, "task is null");
		if (!plugin.isEnabled()) {
			return null;
		}

		try {
			return Bukkit.getScheduler().runTaskLaterAsynchronously(plugin, task, delay);
		} catch (IllegalPluginAccessException e) {
			// Couldn't register task: The plugin got disabled just now.
			return null;
		}
	}

	/**
	 * Gets the number of currently running asynchronous tasks that were scheduled by
	 * {@link #runAsync(Plugin, Runnable, long)}.
	 * <p>
	 * Only tracked on regionized servers.
	 * 
	 * @return the number of running asynchronous tasks
	 */
	public static int getActiveAsyncTasks() {
		return activeAsyncTasks.get();
	}

	/**
	 * Cancels all tasks that have been scheduled so far, except for cleanup tasks.
	 * 
	 * @param plugin
	 *            the plugin, not <code>null</code>
	 */
	public static void cancelTasks(Plugin plugin) {
		if (!REGIONIZED) {
			Bukkit.getScheduler().cancelTasks(plugin);
			return;
		}

		// There is no way to list the tasks of the individual regions and entities. They cancel
		// themselves once they notice that they are outdated.
		run(() -> generation++);
		FoliaRegions.cancelTasks(plugin);
	}

	private RegionThreading() {
	}
}
