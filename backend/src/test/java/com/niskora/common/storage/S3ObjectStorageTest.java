package com.niskora.common.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.niskora.common.ObjectKey;
import com.niskora.common.ObjectStorage;
import com.niskora.common.ObjectStorageContract;
import com.niskora.common.ObjectStorageException;
import com.niskora.common.StorageArea;
import com.niskora.common.StoredObject;
import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.URI;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.exception.AbortedException;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

/** The S3 adapter, against a real RustFS. The contract every adapter keeps runs here too. */
class S3ObjectStorageTest extends ObjectStorageContract {

  private static final String BUCKET = "niskora-test";
  private static final String REGION = "us-east-1";
  private static final byte[] BYTES = {1, 2, 3};
  private static final String WRONG_SECRET = "wrong-secret";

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
            .forcePathStyle(true)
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
  void putWithWrongCredentialsFailsWithAnObjectStorageException() {
    ObjectKey key = new ObjectKey(StorageArea.PHOTOS, "p.jpg");
    try (S3ObjectStorage broken =
        S3ObjectStorage.create(properties(rustfs.endpoint(), BUCKET, WRONG_SECRET))) {
      assertThatThrownBy(
              () -> broken.put(key, new ByteArrayInputStream(BYTES), BYTES.length, "image/jpeg"))
          .isInstanceOf(ObjectStorageException.class)
          .hasMessageContaining(key.value())
          .hasCauseInstanceOf(SdkException.class)
          .satisfies(S3ObjectStorageTest::assertThatTheSecretIsNotIn);
    }
  }

  @Test
  void getWithWrongCredentialsFailsWithAnObjectStorageException() {
    ObjectKey key = new ObjectKey(StorageArea.PHOTOS, "p.jpg");
    try (S3ObjectStorage broken =
        S3ObjectStorage.create(properties(rustfs.endpoint(), BUCKET, WRONG_SECRET))) {
      assertThatThrownBy(() -> broken.get(key))
          .isInstanceOf(ObjectStorageException.class)
          .hasMessageContaining(key.value())
          .hasCauseInstanceOf(SdkException.class)
          .satisfies(S3ObjectStorageTest::assertThatTheSecretIsNotIn);
    }
  }

  @Test
  void putToAnUnreachableObjectStorageFailsWithAnObjectStorageException() {
    ObjectKey key = new ObjectKey(StorageArea.PHOTOS, "p.jpg");
    try (S3ObjectStorage broken =
        S3ObjectStorage.create(
            properties(URI.create("http://localhost:1"), BUCKET, RustFsContainer.SECRET_KEY))) {
      assertThatThrownBy(
              () -> broken.put(key, new ByteArrayInputStream(BYTES), BYTES.length, "image/jpeg"))
          .isInstanceOf(ObjectStorageException.class)
          .hasMessageContaining(key.value())
          .hasCauseInstanceOf(SdkException.class);
    }
  }

  @Test
  void getFromAnUnreachableObjectStorageFailsWithAnObjectStorageException() {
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

  @Test
  void putOfAStreamThatCannotBeRewoundFailsWithAnObjectStorageException() {
    ObjectKey key = new ObjectKey(StorageArea.PHOTOS, "p.jpg");
    InputStream onceOnly =
        new FilterInputStream(new ByteArrayInputStream(BYTES)) {
          @Override
          public boolean markSupported() {
            return false;
          }
        };
    try (S3ObjectStorage broken =
        S3ObjectStorage.create(
            properties(URI.create("http://localhost:1"), BUCKET, RustFsContainer.SECRET_KEY))) {
      assertThatThrownBy(() -> broken.put(key, onceOnly, BYTES.length, "image/jpeg"))
          .isInstanceOf(ObjectStorageException.class)
          .hasMessageContaining(key.value())
          .hasCauseInstanceOf(IllegalStateException.class);
    }
  }

  @Test
  void anInterruptedReadSurfacesAsAnInterruptedIOExceptionAndKeepsTheInterrupt()
      throws IOException {
    ObjectKey key = new ObjectKey(StorageArea.PHOTOS, "interrupted-read.bin");
    byte[] bytes = new byte[100 * 1024];
    storage.put(key, new ByteArrayInputStream(bytes), bytes.length, "application/octet-stream");

    try (StoredObject stored = storage.get(key).orElseThrow()) {
      Thread.currentThread().interrupt();
      try {
        assertThatThrownBy(() -> stored.content().read())
            .isInstanceOf(InterruptedIOException.class)
            .hasCauseInstanceOf(AbortedException.class);
        assertThat(Thread.currentThread().isInterrupted()).isTrue();
      } finally {
        Thread.interrupted();
      }
    }
  }

  @Test
  void anySdkFailureWhileReadingSurfacesAsAnIOException() throws IOException {
    ObjectKey key = new ObjectKey(StorageArea.PHOTOS, "interrupted-skip.bin");
    storage.put(key, new ByteArrayInputStream(BYTES), BYTES.length, "application/octet-stream");

    try (StoredObject stored = storage.get(key).orElseThrow()) {
      Thread.currentThread().interrupt();
      try {
        assertThatThrownBy(() -> stored.content().skip(1)).isInstanceOf(IOException.class);
        assertThatThrownBy(() -> stored.content().read(new byte[2], 0, 2))
            .isInstanceOf(IOException.class);
      } finally {
        Thread.interrupted();
      }
    }
  }

  private static void assertThatTheSecretIsNotIn(Throwable failure) {
    for (Throwable t = failure; t != null; t = t.getCause()) {
      assertThat(String.valueOf(t.getMessage())).doesNotContain(WRONG_SECRET);
    }
  }

  private static ObjectStorageProperties properties(URI endpoint, String bucket, String secretKey) {
    return new ObjectStorageProperties(
        endpoint, REGION, bucket, RustFsContainer.ACCESS_KEY, secretKey);
  }
}
