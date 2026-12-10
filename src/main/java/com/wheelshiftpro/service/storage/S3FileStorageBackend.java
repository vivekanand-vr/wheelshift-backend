package com.wheelshiftpro.service.storage;

import com.wheelshiftpro.exception.FileStorageException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ClientBuilder;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.io.InputStream;
import java.net.URI;

/**
 * Files in an S3 bucket (or an S3-compatible store such as MinIO or Cloudflare R2 via {@code endpoint}). Objects
 * are private; downloads keep streaming through {@code /api/v1/files/...} so the signed-URL and access rules
 * stay the same.
 *
 * <p>Startup fails when the configuration is incomplete: no bucket or region, or only one of access key / secret
 * key (both empty = the default AWS credentials chain, e.g. an IAM role). With
 * {@code file.storage.s3.verify-on-startup=true} (default) the bucket is also checked with HeadBucket.
 */
@Component
@ConditionalOnProperty(name = "file.storage.type", havingValue = "s3")
@Slf4j
public class S3FileStorageBackend implements FileStorageBackend, DisposableBean {

    private final S3Client s3;
    private final String bucket;

    @Autowired
    public S3FileStorageBackend(@Value("${file.storage.s3.bucket-name:}") String bucket,
                                @Value("${file.storage.s3.region:}") String region,
                                @Value("${file.storage.s3.access-key:}") String accessKey,
                                @Value("${file.storage.s3.secret-key:}") String secretKey,
                                @Value("${file.storage.s3.endpoint:}") String endpoint,
                                @Value("${file.storage.s3.path-style-access:false}") boolean pathStyle,
                                @Value("${file.storage.s3.verify-on-startup:true}") boolean verifyOnStartup) {
        this(buildClient(bucket, region, accessKey, secretKey, endpoint, pathStyle), bucket, verifyOnStartup);
    }

    /** For tests: an existing client. */
    S3FileStorageBackend(S3Client s3, String bucket, boolean verifyOnStartup) {
        this.s3 = s3;
        this.bucket = bucket;
        if (verifyOnStartup) {
            try {
                s3.headBucket(HeadBucketRequest.builder().bucket(bucket).build());
            } catch (SdkException e) {
                throw new IllegalStateException("file.storage.type=s3 but bucket '" + bucket
                        + "' is not reachable with the configured credentials: " + e.getMessage(), e);
            }
        }
        log.info("File storage: S3 bucket {}", bucket);
    }

    static S3Client buildClient(String bucket, String region, String accessKey, String secretKey,
                                String endpoint, boolean pathStyle) {
        validate(bucket, region, accessKey, secretKey);
        AwsCredentialsProvider credentials = StringUtils.hasText(accessKey)
                ? StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey, secretKey))
                : DefaultCredentialsProvider.builder().build();
        S3ClientBuilder builder = S3Client.builder()
                .region(Region.of(region))
                .credentialsProvider(credentials)
                .forcePathStyle(pathStyle);
        if (StringUtils.hasText(endpoint)) {
            builder.endpointOverride(URI.create(endpoint));
        }
        return builder.build();
    }

    /** Fail-fast checks of the S3 settings (no network). */
    static void validate(String bucket, String region, String accessKey, String secretKey) {
        if (!StringUtils.hasText(bucket)) {
            throw new IllegalStateException("file.storage.type=s3 requires file.storage.s3.bucket-name (S3_BUCKET_NAME)");
        }
        if (!StringUtils.hasText(region)) {
            throw new IllegalStateException("file.storage.type=s3 requires file.storage.s3.region (AWS_REGION)");
        }
        if (StringUtils.hasText(accessKey) != StringUtils.hasText(secretKey)) {
            throw new IllegalStateException("file.storage.s3.access-key and secret-key must both be set "
                    + "(or both left empty to use the default AWS credentials chain)");
        }
    }

    @Override
    public String type() {
        return "s3";
    }

    @Override
    public void store(String key, InputStream content, long size, String contentType) {
        try {
            s3.putObject(PutObjectRequest.builder().bucket(bucket).key(key).contentType(contentType).build(),
                    RequestBody.fromInputStream(content, size));
        } catch (SdkException e) {
            throw new FileStorageException("Could not store file " + key + " in S3", e);
        }
    }

    @Override
    public Resource load(String key) {
        try {
            ResponseInputStream<GetObjectResponse> object =
                    s3.getObject(GetObjectRequest.builder().bucket(bucket).key(key).build());
            Long length = object.response().contentLength();
            String filename = key.substring(key.lastIndexOf('/') + 1);
            return new InputStreamResource(object) {
                @Override
                public long contentLength() {
                    return length != null ? length : -1;
                }

                @Override
                public String getFilename() {
                    return filename;
                }
            };
        } catch (NoSuchKeyException e) {
            throw new FileStorageException("File not found in S3: " + key, e);
        } catch (SdkException e) {
            throw new FileStorageException("Could not read file " + key + " from S3", e);
        }
    }

    @Override
    public void delete(String key) {
        try {
            s3.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(key).build());
        } catch (SdkException e) {
            throw new FileStorageException("Could not delete file " + key + " from S3", e);
        }
    }

    @Override
    public boolean exists(String key) {
        try {
            s3.headObject(HeadObjectRequest.builder().bucket(bucket).key(key).build());
            return true;
        } catch (NoSuchKeyException e) {
            return false;
        } catch (software.amazon.awssdk.services.s3.model.S3Exception e) {
            if (e.statusCode() == 404) {
                return false;
            }
            throw new FileStorageException("Could not check file " + key + " in S3", e);
        }
    }

    @Override
    public void destroy() {
        s3.close();
    }
}
