package com.niskora.common.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.niskora.common.ObjectKey;
import com.niskora.common.ObjectStorage;
import com.niskora.common.ObjectStorageContract;
import com.niskora.common.ObjectStorageException;
import com.niskora.common.StorageArea;
import java.io.ByteArrayInputStream;
import java.net.URI;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;

/** The S3 adapter, against a real RustFS. The contract every adapter keeps runs here too. */
class S3ObjectStorageTest extends ObjectStorageContract {

  private static final String BUCKET = "niskora-test";
  private static final String REGION = "us-east-1";
  private static final byte[] BYTES = {1, 2, 3};

  private static RustFsContainer rustfs;

  private S3ObjectStorage storage;

  @BeforeAll
  static void startRustFsWithABucket() {
    rustfs = new RustFsContainer();
    rustfs.start();
    try (S3Client admin =
        S3Client.builder()
            .endpointOverride(rustfs.endpoint())
            .region(Region.of(REGION))
            .credentialsProvider(
                StaticCredentialsProvider.create(
                    AwsBasicCredentials.create(
                        RustFsContainer.ACCESS_KEY, RustFsContainer.SECRET_KEY)))
            .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build())
            .build()) {
      admin.createBucket(b -> b.bucket(BUCKET));
    }
  }

  @AfterAll
  static void stopRustFs() {
    rustfs.stop();
  }

  @BeforeEach
  void openTheAdapter() {
    storage =
        S3ObjectStorage.create(properties(rustfs.endpoint(), BUCKET, RustFsContainer.SECRET_KEY));
  }

  @AfterEach
  void closeTheAdapter() {
    storage.close();
  }

  @Override
  protected ObjectStorage storage() {
    return storage;
  }

  @Test
  void putToAMissingBucketFailsWithAnObjectStorageException() {
    ObjectKey key = new ObjectKey(StorageArea.PHOTOS, "p.jpg");
    try (S3ObjectStorage broken =
        S3ObjectStorage.create(
            properties(rustfs.endpoint(), "no-such-bucket", RustFsContainer.SECRET_KEY))) {
      assertThatThrownBy(
              () -> broken.put(key, new ByteArrayInputStream(BYTES), BYTES.length, "image/jpeg"))
          .isInstanceOf(ObjectStorageException.class)
          .hasMessageContaining(key.value())
          .hasCauseInstanceOf(SdkException.class);
    }
  }

  @Test
  void getFromAMissingBucketFailsWithAnObjectStorageException() {
    ObjectKey key = new ObjectKey(StorageArea.PHOTOS, "p.jpg");
    try (S3ObjectStorage broken =
        S3ObjectStorage.create(
            properties(rustfs.endpoint(), "no-such-bucket", RustFsContainer.SECRET_KEY))) {
      assertThatThrownBy(() -> broken.get(key))
          .isInstanceOf(ObjectStorageException.class)
          .hasMessageContaining(key.value())
          .hasCauseInstanceOf(SdkException.class);
    }
  }

  @Test
  void wrongCredentialsFailWithAnObjectStorageException() {
    ObjectKey key = new ObjectKey(StorageArea.PHOTOS, "p.jpg");
    try (S3ObjectStorage broken =
        S3ObjectStorage.create(properties(rustfs.endpoint(), BUCKET, "wrong-secret"))) {
      assertThatThrownBy(() -> broken.get(key))
          .isInstanceOf(ObjectStorageException.class)
          .satisfies(e -> {
            for (Throwable t = e; t != null; t = t.getCause()) {
              assertThat(String.valueOf(t.getMessage())).doesNotContain("wrong-secret");
            }
          });
    }
  }

  @Test
  void anUnreachableObjectStorageFailsWithAnObjectStorageException() {
    ObjectKey key = new ObjectKey(StorageArea.PHOTOS, "p.jpg");
    try (S3ObjectStorage broken =
        S3ObjectStorage.create(
            properties(URI.create("http://localhost:1"), BUCKET, RustFsContainer.SECRET_KEY))) {
      assertThatThrownBy(() -> broken.get(key))
          .isInstanceOf(ObjectStorageException.class)
          .hasMessageContaining(key.value())
          .hasCauseInstanceOf(SdkException.class);
    }
  }

  private static ObjectStorageProperties properties(URI endpoint, String bucket, String secretKey) {
    return new ObjectStorageProperties(
        endpoint, REGION, bucket, RustFsContainer.ACCESS_KEY, secretKey);
  }
}
