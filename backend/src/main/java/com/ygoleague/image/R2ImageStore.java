package com.ygoleague.image;

import java.net.URI;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import jakarta.annotation.PreDestroy;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.S3Exception;

/**
 * Images in a Cloudflare R2 bucket (YGO-88), keyed by {@link ImageKey#path()} ({@code small/46986414.webp}), through
 * R2's S3-compatible API. Production's store: a container's disk is wiped on every deploy ({@link ImageStoreGuard}).
 *
 * <p>The same bucket is served publicly at {@code cards.<domain>} behind Cloudflare's cache, so browsers load images
 * straight from there; the backend only fills it (and serves an image itself when the bucket doesn't have it yet).
 * Each object carries the one-year immutable cache header, so the CDN and browsers keep it.
 *
 * <p>Settings ({@code app.images.r2.*}, from {@code R2_*} environment variables): the account's S3 endpoint
 * ({@code https://<account id>.r2.cloudflarestorage.com}), the bucket, and an R2 API token's key pair with
 * read and write access to that bucket only.
 */
@Component
@ConditionalOnProperty(name = "app.images.store", havingValue = "r2")
class R2ImageStore implements ImageStore {

    static final String CACHE_CONTROL = "public, max-age=31536000, immutable";

    private final S3Client s3;
    private final String bucket;

    @Autowired   // the one Spring uses; the other is for tests
    R2ImageStore(@Value("${app.images.r2.endpoint}") String endpoint,
                 @Value("${app.images.r2.bucket}") String bucket,
                 @Value("${app.images.r2.access-key-id}") String accessKeyId,
                 @Value("${app.images.r2.secret-access-key}") String secretAccessKey) {
        this(client(URI.create(endpoint), accessKeyId, secretAccessKey), bucket);
    }

    R2ImageStore(S3Client s3, String bucket) {
        this.s3 = s3;
        this.bucket = bucket;
    }

    static S3Client client(URI endpoint, String accessKeyId, String secretAccessKey) {
        return S3Client.builder()
                .endpointOverride(endpoint)
                .region(Region.of("auto"))   // R2 has no regions; "auto" is what it expects
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKeyId, secretAccessKey)))
                .forcePathStyle(true)        // https://<endpoint>/<bucket>/<key>: no per-bucket DNS names needed
                // Newer SDKs add checksums R2 doesn't fully support; send and check them only where S3 requires it.
                .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED)
                .httpClient(UrlConnectionHttpClient.create())
                .build();
    }

    @Override
    public Optional<byte[]> get(ImageKey key) {
        try {
            return Optional.of(s3.getObjectAsBytes(r -> r.bucket(bucket).key(key.path())).asByteArray());
        } catch (NoSuchKeyException e) {
            return Optional.empty();
        }
    }

    @Override
    public boolean exists(ImageKey key) {
        try {
            s3.headObject(r -> r.bucket(bucket).key(key.path()));
            return true;
        } catch (S3Exception e) {
            // A HEAD has no body, so a missing object is a bare 404 rather than always NoSuchKey.
            if (e.statusCode() == 404) return false;
            throw e;
        }
    }

    /**
     * Lists the bucket under {@code <size>/}: up to 1,000 names per request, so a few requests for a whole pool. Both
     * formats share the folder, so a size's full listing is about twice as long once WebPs are stored.
     */
    @Override
    public Set<Long> stored(ImageVariant variant, ImageFormat format) {
        Set<Long> out = new HashSet<>();
        s3.listObjectsV2Paginator(r -> r.bucket(bucket).prefix(variant.path() + "/")).contents()
                .forEach(o -> ImageKey.passcodeOf(o.key().substring(o.key().lastIndexOf('/') + 1), format).ifPresent(out::add));
        return out;
    }

    /** One PUT: an object store write is atomic, so readers never see part of an image. */
    @Override
    public void put(ImageKey key, byte[] image) {
        s3.putObject(r -> r.bucket(bucket).key(key.path()).contentType(key.format().contentType()).cacheControl(CACHE_CONTROL),
                RequestBody.fromBytes(image));
    }

    @PreDestroy
    void close() {
        s3.close();
    }
}
