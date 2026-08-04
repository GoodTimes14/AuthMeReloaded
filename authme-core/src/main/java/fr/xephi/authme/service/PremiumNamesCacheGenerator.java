package fr.xephi.authme.service;

import fr.xephi.authme.datasource.DataSource;
import fr.xephi.authme.initialization.DataFolder;

import javax.inject.Inject;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Locale;
import java.util.SortedSet;
import java.util.TreeSet;

/**
 * Generates the premium username cache consumed by the AuthMe proxy plugins.
 */
public class PremiumNamesCacheGenerator {

    public static final String CACHE_FILE_NAME = "premium_names.cache";

    private final DataSource dataSource;
    private final Path cacheFile;

    @Inject
    public PremiumNamesCacheGenerator(DataSource dataSource, @DataFolder File dataFolder) {
        this.dataSource = dataSource;
        this.cacheFile = dataFolder.toPath().resolve(CACHE_FILE_NAME);
    }

    /**
     * Retrieves all premium usernames from the database and atomically replaces the cache file.
     *
     * @return details about the generated cache
     * @throws IOException if the cache cannot be written
     */
    public GenerationResult generate() throws IOException {
        SortedSet<String> premiumNames = normalizeNames(dataSource.getPremiumUsernames());
        Path parent = cacheFile.getParent();
        Files.createDirectories(parent);
        Path temporaryFile = Files.createTempFile(parent, CACHE_FILE_NAME, ".tmp");
        try {
            Files.write(temporaryFile, premiumNames, StandardCharsets.UTF_8);
            replaceCacheFile(temporaryFile);
        } catch (IOException e) {
            try {
                Files.deleteIfExists(temporaryFile);
            } catch (IOException cleanupException) {
                e.addSuppressed(cleanupException);
            }
            throw e;
        }
        return new GenerationResult(cacheFile, premiumNames.size());
    }

    private void replaceCacheFile(Path temporaryFile) throws IOException {
        try {
            Files.move(temporaryFile, cacheFile,
                StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(temporaryFile, cacheFile, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static SortedSet<String> normalizeNames(List<String> names) {
        SortedSet<String> normalizedNames = new TreeSet<>();
        for (String name : names) {
            if (name != null) {
                String normalizedName = name.trim().toLowerCase(Locale.ROOT);
                if (!normalizedName.isEmpty()) {
                    normalizedNames.add(normalizedName);
                }
            }
        }
        return normalizedNames;
    }

    /**
     * Result of generating a premium username cache.
     *
     * @param cacheFile the generated file
     * @param nameCount the number of unique names written
     */
    public record GenerationResult(Path cacheFile, int nameCount) {
    }
}
