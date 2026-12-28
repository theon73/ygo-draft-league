package com.ygoleague.image;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Uploads as files under {@code app.cosmetics.local-dir}, named {@code <key>.webp} (dev). */
@Component
@ConditionalOnProperty(name = "app.images.store", havingValue = "local", matchIfMissing = true)
class LocalDiskUploadStore implements UploadStore {

    private final Path root;

    LocalDiskUploadStore(@Value("${app.cosmetics.local-dir}") Path root) {
        this.root = root.toAbsolutePath().normalize();
    }

    @Override
    public Optional<byte[]> get(String key) {
        try {
            return Optional.of(Files.readAllBytes(file(key)));
        } catch (NoSuchFileException e) {
            return Optional.empty();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void put(String key, byte[] webp) {
        Path target = file(key);
        try {
            Files.createDirectories(root);
            // Written beside it, then renamed: the rename is atomic, so a reader never sees part of a file.
            Path tmp = Files.createTempFile(root, ".incoming-", ".tmp");
            try {
                Files.write(tmp, webp);
                Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(tmp);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void delete(String key) {
        try {
            Files.deleteIfExists(file(key));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private Path file(String key) {
        return root.resolve(UploadStore.checked(key) + ".webp");
    }
}
