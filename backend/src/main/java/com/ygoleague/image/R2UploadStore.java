package com.ygoleague.image;

import java.util.Optional;

import jakarta.annotation.PreDestroy;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;

/**
 * Uploads in the card images' R2 bucket (production), as {@code cosmetics/<key>.webp}: the same bucket and token, so
 * nothing new to set up. The backend serves them ({@code /api/cosmetic-files/<key>}), not the bucket's public domain,
 * so a removed one stops loading at once: the public domain would keep serving it from Cloudflare's cache.
 */
@Component
@ConditionalOnProperty(name = "app.images.store", havingValue = "r2")
class R2UploadStore implements UploadStore {

    static final String PREFIX = "cosmetics/";

    private final S3Client s3;
    private final String bucket;

    R2UploadStore(@Value("${app.images.r2.endpoint}") String endpoint,
                  @Value("${app.images.r2.bucket}") String bucket,
                  @Value("${app.images.r2.access-key-id}") String accessKeyId,
                  @Value("${app.images.r2.secret-access-key}") String secretAccessKey) {
        this.s3 = R2ImageStore.client(java.net.URI.create(endpoint), accessKeyId, secretAccessKey);
        this.bucket = bucket;
    }

    @Override
    public Optional<byte[]> get(String key) {
        try {
            return Optional.of(s3.getObjectAsBytes(r -> r.bucket(bucket).key(path(key))).asByteArray());
        } catch (NoSuchKeyException e) {
            return Optional.empty();
        }
    }

    @Override
    public void put(String key, byte[] webp) {
        s3.putObject(r -> r.bucket(bucket).key(path(key)).contentType("image/webp"), RequestBody.fromBytes(webp));
    }

    @Override
    public void delete(String key) {
        s3.deleteObject(r -> r.bucket(bucket).key(path(key)));
    }

    private static String path(String key) {
        return PREFIX + UploadStore.checked(key) + ".webp";
    }

    @PreDestroy
    void close() {
        s3.close();
    }
}
