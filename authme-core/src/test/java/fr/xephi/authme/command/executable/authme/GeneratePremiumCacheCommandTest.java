package fr.xephi.authme.command.executable.authme;

import fr.xephi.authme.TestHelper;
import fr.xephi.authme.service.BukkitService;
import fr.xephi.authme.service.PremiumNamesCacheGenerator;
import fr.xephi.authme.service.PremiumNamesCacheGenerator.GenerationResult;
import org.bukkit.command.CommandSender;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Collections;

import static fr.xephi.authme.service.BukkitServiceTestHelper.setBukkitServiceToRunTaskAsynchronously;
import static fr.xephi.authme.service.BukkitServiceTestHelper.setBukkitServiceToScheduleSyncTaskFromOptionallyAsyncTask;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.hamcrest.MockitoHamcrest.argThat;

@ExtendWith(MockitoExtension.class)
class GeneratePremiumCacheCommandTest {

    @InjectMocks
    private GeneratePremiumCacheCommand command;

    @Mock
    private PremiumNamesCacheGenerator cacheGenerator;
    @Mock
    private BukkitService bukkitService;
    @Mock
    private CommandSender sender;

    @BeforeAll
    static void setUpLogger() {
        TestHelper.setupLogger();
    }

    @Test
    void shouldGenerateCacheAsynchronouslyAndReportResult() throws IOException {
        setBukkitServiceToRunTaskAsynchronously(bukkitService);
        setBukkitServiceToScheduleSyncTaskFromOptionallyAsyncTask(bukkitService);
        given(cacheGenerator.generate()).willReturn(new GenerationResult(Path.of("premium_names.cache"), 42));

        command.executeCommand(sender, Collections.emptyList());

        verify(cacheGenerator).generate();
        verify(sender).sendMessage(argThat(containsString("Generated 42 premium username(s)")));
    }

    @Test
    void shouldReportGenerationFailure() throws IOException {
        setBukkitServiceToRunTaskAsynchronously(bukkitService);
        setBukkitServiceToScheduleSyncTaskFromOptionallyAsyncTask(bukkitService);
        given(cacheGenerator.generate()).willThrow(new IOException("disk full"));

        command.executeCommand(sender, Collections.emptyList());

        verify(sender).sendMessage(argThat(containsString("Failed to generate premium username cache")));
    }
}
