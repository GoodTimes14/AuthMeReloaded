package fr.xephi.authme.service;

import fr.xephi.authme.datasource.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

class PremiumNamesCacheGeneratorTest {

    @TempDir
    private Path tempDirectory;

    @Test
    void shouldGenerateNormalizedDeduplicatedCacheFromDatabase() throws IOException {
        DataSource dataSource = mock(DataSource.class);
        given(dataSource.getPremiumUsernames()).willReturn(
            Arrays.asList("Charlie", " alice ", "ALICE", "", null, "bob"));
        PremiumNamesCacheGenerator generator =
            new PremiumNamesCacheGenerator(dataSource, tempDirectory.toFile());

        PremiumNamesCacheGenerator.GenerationResult result = generator.generate();

        Path cacheFile = tempDirectory.resolve(PremiumNamesCacheGenerator.CACHE_FILE_NAME);
        assertEquals(cacheFile, result.cacheFile());
        assertEquals(3, result.nameCount());
        assertEquals(Arrays.asList("alice", "bob", "charlie"), Files.readAllLines(cacheFile));
    }

    @Test
    void shouldReplaceAnExistingCacheWithAnEmptyDatabaseResult() throws IOException {
        Path cacheFile = tempDirectory.resolve(PremiumNamesCacheGenerator.CACHE_FILE_NAME);
        Files.writeString(cacheFile, "stale-name\n");
        DataSource dataSource = mock(DataSource.class);
        given(dataSource.getPremiumUsernames()).willReturn(Arrays.asList());
        PremiumNamesCacheGenerator generator =
            new PremiumNamesCacheGenerator(dataSource, tempDirectory.toFile());

        PremiumNamesCacheGenerator.GenerationResult result = generator.generate();

        assertEquals(0, result.nameCount());
        assertEquals(Arrays.asList(), Files.readAllLines(cacheFile));
    }
}
