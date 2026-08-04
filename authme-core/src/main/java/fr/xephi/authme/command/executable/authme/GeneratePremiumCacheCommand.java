package fr.xephi.authme.command.executable.authme;

import fr.xephi.authme.ConsoleLogger;
import fr.xephi.authme.command.ExecutableCommand;
import fr.xephi.authme.output.ConsoleLoggerFactory;
import fr.xephi.authme.service.BukkitService;
import fr.xephi.authme.service.PremiumNamesCacheGenerator;
import fr.xephi.authme.service.PremiumNamesCacheGenerator.GenerationResult;
import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;

import javax.inject.Inject;
import java.io.IOException;
import java.util.List;

/**
 * Command that creates a complete premium username cache for a proxy installation.
 */
public class GeneratePremiumCacheCommand implements ExecutableCommand {

    private final ConsoleLogger logger = ConsoleLoggerFactory.get(GeneratePremiumCacheCommand.class);

    @Inject
    private PremiumNamesCacheGenerator cacheGenerator;
    @Inject
    private BukkitService bukkitService;

    @Override
    public void executeCommand(CommandSender sender, List<String> arguments) {
        sender.sendMessage(ChatColor.YELLOW + "Generating premium username cache from the database...");
        bukkitService.runTaskAsynchronously(() -> generateCache(sender));
    }

    private void generateCache(CommandSender sender) {
        try {
            GenerationResult result = cacheGenerator.generate();
            sendResult(sender, ChatColor.GREEN + "Generated " + result.nameCount()
                + " premium username(s) in " + result.cacheFile().toAbsolutePath());
        } catch (IOException | RuntimeException e) {
            logger.warning("Failed to generate premium username cache: " + e.getMessage());
            sendResult(sender, ChatColor.RED + "Failed to generate premium username cache. Check the server log.");
        }
    }

    private void sendResult(CommandSender sender, String message) {
        bukkitService.scheduleSyncTaskFromOptionallyAsyncTask(() -> sender.sendMessage(message));
    }
}
