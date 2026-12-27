package com.nisovin.shopkeepers.commands.shopkeepers;

import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;

import com.nisovin.shopkeepers.SKShopkeepersPlugin;
import com.nisovin.shopkeepers.api.ShopkeepersPlugin;
import com.nisovin.shopkeepers.lang.Messages;

import de.blablubbabc.commons.commands.Command;
import de.blablubbabc.commons.commands.CommandException;
import de.blablubbabc.commons.commands.CommandInput;
import de.blablubbabc.commons.commands.context.CommandContextView;
import de.blablubbabc.commons.ui.UISessionManager;
import de.blablubbabc.commons.util.bukkit.RegionThreading;

class CommandReload extends Command {

	private static final long UI_CLOSE_DELAY_TICKS = 5L;

	private final SKShopkeepersPlugin plugin;

	CommandReload(SKShopkeepersPlugin plugin) {
		super("reload");
		this.plugin = plugin;

		// Set permission:
		this.setPermission(ShopkeepersPlugin.RELOAD_PERMISSION);

		// Set description:
		this.setDescription(Messages.commandDescriptionReload);
	}

	@Override
	protected void execute(CommandInput input, CommandContextView context) throws CommandException {
		CommandSender sender = input.getSender();

		if (!RegionThreading.isRegionized()) {
			this.reload(sender);
			return;
		}

		// Open UIs can only be closed by the regions of the players. This needs to happen before we
		// disable the plugin:
		UISessionManager.getInstance().abortUISessionsDelayed();
		RegionThreading.runGlobal(plugin, () -> this.reload(sender), UI_CLOSE_DELAY_TICKS);
	}

	private void reload(CommandSender sender) {
		plugin.reload();
		sender.sendMessage(ChatColor.GREEN + "Shopkeepers plugin reloaded!");
	}
}
