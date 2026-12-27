package de.blablubbabc.commons.util.bukkit;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;

/**
 * Marks an event handler that is invoked without acquiring the plugin lock.
 * <p>
 * This is meant for frequently called event handlers. They must not access any state that is not
 * safe to be accessed concurrently.
 * 
 * @see EventUtils#registerEvents(Listener, Plugin)
 * @see RegionThreading
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Unguarded {
}
