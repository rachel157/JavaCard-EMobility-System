package com.xanhsm.service;

import com.xanhsm.common.AvatarStorageException;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.net.URI;
import java.util.UUID;

@Service
public class CloudflareR2AvatarStorageService implements AvatarStorageService {

    private static final Logger log = LoggerFactory.getLogger(CloudflareR2AvatarStorageService.class);

    private final boolean enabled;
    private final String bucket;
    private final String publicBaseUrl;
    private final S3Client s3Client;

    public CloudflareR2AvatarStorageService(
            @Value("${xanhsm.storage.r2.enabled:true}") boolean enabledFlag,
            @Value("${xanhsm.storage.r2.account-id:}") String accountId,
            @Value("${xanhsm.storage.r2.access-key-id:}") String accessKeyId,
            @Value("${xanhsm.storage.r2.secret-access-key:}") String secretAccessKey,
            @Value("${xanhsm.storage.r2.bucket:}") String bucket,
            @Value("${xanhsm.storage.r2.public-url:}") String publicUrl
    ) {
        String trimmedAccountId = safeTrim(accountId);
        String trimmedAccessKey = safeTrim(accessKeyId);
        String trimmedSecretKey = safeTrim(secretAccessKey);
        String trimmedBucket = safeTrim(bucket);
        String trimmedPublicUrl = stripTrailingSlashes(safeTrim(publicUrl));

        boolean hasAllCredentials = !trimmedAccountId.isEmpty()
                && !trimmedAccessKey.isEmpty()
                && !trimmedSecretKey.isEmpty()
                && !trimmedBucket.isEmpty()
                && !trimmedPublicUrl.isEmpty();

        this.enabled = enabledFlag && hasAllCredentials;
        this.bucket = trimmedBucket;
        this.publicBaseUrl = trimmedPublicUrl;

        if (this.enabled) {
            URI endpoint = URI.create("https://" + trimmedAccountId + ".r2.cloudflarestorage.com");
            this.s3Client = S3Client.builder()
                    .httpClientBuilder(UrlConnectionHttpClient.builder())
                    .endpointOverride(endpoint)
                    .region(Region.of("auto"))
                    .credentialsProvider(StaticCredentialsProvider.create(
                            AwsBasicCredentials.create(trimmedAccessKey, trimmedSecretKey)))
                    .serviceConfiguration(S3Configuration.builder()
                            .pathStyleAccessEnabled(true)
                            .build())
                    .build();
            log.info("Cloudflare R2 avatar storage enabled (bucket={}, publicUrl={})", this.bucket, this.publicBaseUrl);
        } else {
            this.s3Client = null;
            log.info("Cloudflare R2 avatar storage disabled (missing credentials or R2_ENABLED=false); using fallback mode.");
        }
    }

    @Override
    public boolean isEnabled() {
        return enabled;
    }

    @Override
    public String uploadAvatar(String keyPrefix, byte[] jpegBytes) {
        if (!enabled || s3Client == null) {
            throw new AvatarStorageException("Hệ thống chưa cấu hình lưu trữ ảnh Cloudflare R2.");
        }
        String normalizedPrefix = stripSlashes(safeTrim(keyPrefix));
        String objectKey = (normalizedPrefix.isEmpty() ? "avatars" : normalizedPrefix)
                + "/" + UUID.randomUUID() + ".jpg";

        try {
            PutObjectRequest request = PutObjectRequest.builder()
                    .bucket(bucket)
                    .key(objectKey)
                    .contentType("image/jpeg")
                    .cacheControl("public, max-age=31536000, immutable")
                    .build();
            s3Client.putObject(request, RequestBody.fromBytes(jpegBytes));
            return publicBaseUrl + "/" + objectKey;
        } catch (Exception ex) {
            log.error("Failed to upload avatar to Cloudflare R2 (key={}): {}", objectKey, ex.getMessage());
            throw new AvatarStorageException("Không thể tải ảnh lên Cloudflare R2. Vui lòng thử lại sau.", ex);
        }
    }

    @Override
    public void deleteByUrl(String avatarUrl) {
        if (!enabled || s3Client == null) {
            return;
        }
        String objectKey = extractObjectKey(publicBaseUrl, avatarUrl);
        if (objectKey == null || objectKey.isEmpty()) {
            return;
        }
        try {
            s3Client.deleteObject(DeleteObjectRequest.builder()
                    .bucket(bucket)
                    .key(objectKey)
                    .build());
        } catch (Exception ex) {
            log.warn("Best-effort R2 avatar delete failed (key={}): {}", objectKey, ex.getMessage());
        }
    }

    public static String extractObjectKey(String publicBaseUrl, String avatarUrl) {
        String base = stripTrailingSlashes(safeTrim(publicBaseUrl));
        String url = safeTrim(avatarUrl);
        if (base.isEmpty() || url.isEmpty()) {
            return null;
        }
        String prefix = base + "/";
        if (!url.startsWith(prefix)) {
            return null;
        }
        String key = url.substring(prefix.length());
        int queryIdx = key.indexOf('?');
        if (queryIdx >= 0) {
            key = key.substring(0, queryIdx);
        }
        return key.isEmpty() ? null : key;
    }

    @PreDestroy
    public void shutdown() {
        if (s3Client != null) {
            s3Client.close();
        }
    }

    private static String safeTrim(String s) {
        return s == null ? "" : s.trim();
    }

    private static String stripTrailingSlashes(String s) {
        int end = s.length();
        while (end > 0 && s.charAt(end - 1) == '/') {
            end--;
        }
        return s.substring(0, end);
    }

    private static String stripSlashes(String s) {
        int start = 0;
        int end = s.length();
        while (start < end && s.charAt(start) == '/') {
            start++;
        }
        while (end > start && s.charAt(end - 1) == '/') {
            end--;
        }
        return s.substring(start, end);
    }
}
