package com.niskora.common.storage;

import com.niskora.common.ObjectKey;
import com.niskora.common.ObjectStorage;
import com.niskora.common.ObjectStorageException;
import com.niskora.common.StoredObject;
import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;

/**
 * The {@link ObjectStorage} port over any S3-compatible service: OCI Object Storage through its
 * Amazon S3 Compatibility API in production, RustFS locally and in tests. It owns the one {@link
 * S3Client} the application uses.
 */
public final class S3ObjectStorage implements ObjectStorage, AutoCloseable {

  /** What a response without a content type is served as (RFC 9110, section 8.3). */
  private static final String UNKNOWN_CONTENT_TYPE = "application/octet-stream";

  private final S3Client client;
  private final String bucket;

  private S3ObjectStorage(S3Client client, String bucket) {
    this.client = client;
    this.bucket = bucket;
  }

  /**
   * Builds the client with the settings an S3-compatible service needs. Checked against the docs on
   * 2026-11-29:
   *
   * <ul>
   *   <li>Path-style requests: OCI's S3 Compatibility API serves {@code
   *       https://<namespace>.compat.objectstorage.<region>.oci.customer-oci.com/<bucket>/<key>},
   *       and RustFS is addressed by host and port, where a bucket subdomain does not resolve.
   *       https://docs.oracle.com/en-us/iaas/Content/Object/Tasks/s3compatibleapi.htm
   *   <li>Checksums only when required: since version 2.30.0 the SDK adds a CRC32 checksum to every
   *       upload and validates one on every download, which an S3-compatible service may not
   *       support. {@code WHEN_REQUIRED} sends and checks one only where the operation demands it.
   *       https://docs.aws.amazon.com/sdk-for-java/latest/developer-guide/s3-checksums.html
   * </ul>
   */
  public static S3ObjectStorage create(ObjectStorageProperties properties) {
    S3Client client =
        S3Client.builder()
            .endpointOverride(properties.endpoint())
            .region(Region.of(properties.region()))
            .credentialsProvider(
                StaticCredentialsProvider.create(
                    AwsBasicCredentials.create(properties.accessKey(), properties.secretKey())))
            .forcePathStyle(true)
            .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
            .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED)
            .build();
    return new S3ObjectStorage(client, properties.bucket());
  }

  @Override
  public void put(ObjectKey key, InputStream content, long length, String contentType) {
    try {
      client.putObject(
          request -> request.bucket(bucket).key(key.value()).contentType(contentType),
          RequestBody.fromInputStream(content, length));
    } catch (SdkException e) {
      throw new ObjectStorageException("Could not store " + key.value(), e);
    }
  }

  @Override
  public Optional<StoredObject> get(ObjectKey key) {
    ResponseInputStream<GetObjectResponse> response;
    try {
      response = client.getObject(request -> request.bucket(bucket).key(key.value()));
    } catch (NoSuchKeyException e) {
      return Optional.empty();
    } catch (SdkException e) {
      throw new ObjectStorageException("Could not read " + key.value(), e);
    }
    Long length = response.response().contentLength();
    if (length == null) {
      closeQuietly(response);
      throw new ObjectStorageException(
          "Could not read " + key.value() + ": the response has no length",
          new IllegalStateException("No Content-Length"));
    }
    String contentType = response.response().contentType();
    return Optional.of(
        new StoredObject(
            response, length, contentType == null ? UNKNOWN_CONTENT_TYPE : contentType));
  }

  @Override
  public void close() {
    client.close();
  }

  private static void closeQuietly(InputStream stream) {
    try {
      stream.close();
    } catch (IOException ignored) {
      // The read already failed; there is nothing more to report.
    }
  }
}
