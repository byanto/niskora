package com.niskora.common;

import static com.niskora.common.StorageArea.DAILY_IMPORTS;
import static com.niskora.common.StorageArea.PHOTOS;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * What every {@link ObjectStorage} keeps, whichever adapter is behind it. Each adapter's test
 * extends this class and returns the same Object Storage from every call to {@code storage()}
 * within one test, a new adapter for each test. Objects may outlive a test, because a real Object
 * Storage keeps its bucket for the whole class, so every contract test uses keys that no other test
 * writes. The methods are public, not package-private, because an adapter's test lives in another
 * package and JUnit only runs the methods it can inherit.
 */
public abstract class ObjectStorageContract {

  protected abstract ObjectStorage storage();

  @Test
  public void getReturnsWhatWasPut() throws IOException {
    ObjectKey key = new ObjectKey(DAILY_IMPORTS, "a/hello.txt");
    put(key, "hello".getBytes(StandardCharsets.UTF_8), "text/plain");

    try (StoredObject stored = storage().get(key).orElseThrow()) {
      assertThat(stored.content().readAllBytes())
          .isEqualTo("hello".getBytes(StandardCharsets.UTF_8));
      assertThat(stored.length()).isEqualTo(5);
      assertThat(stored.contentType()).isEqualTo("text/plain");
    }
  }

  @Test
  public void getOfAKeyNeverPutIsEmpty() {
    assertThat(storage().get(new ObjectKey(DAILY_IMPORTS, "never/put.txt"))).isEmpty();
  }

  @Test
  public void putOnAnExistingKeyReplacesIt() throws IOException {
    ObjectKey key = new ObjectKey(DAILY_IMPORTS, "same.txt");
    put(key, "one".getBytes(StandardCharsets.UTF_8), "text/plain");
    put(key, "two".getBytes(StandardCharsets.UTF_8), "text/plain");

    assertThat(contentOf(key)).isEqualTo("two".getBytes(StandardCharsets.UTF_8));
  }

  @Test
  public void theSameNameInTwoAreasIsTwoObjects() throws IOException {
    ObjectKey daily = new ObjectKey(DAILY_IMPORTS, "x.xlsx");
    ObjectKey photo = new ObjectKey(PHOTOS, "x.xlsx");
    put(daily, "daily".getBytes(StandardCharsets.UTF_8), "text/plain");
    put(photo, "photo".getBytes(StandardCharsets.UTF_8), "text/plain");

    assertThat(contentOf(daily)).isEqualTo("daily".getBytes(StandardCharsets.UTF_8));
    assertThat(contentOf(photo)).isEqualTo("photo".getBytes(StandardCharsets.UTF_8));
  }

  @Test
  public void aLargeFileComesBackIntact() throws IOException {
    byte[] bytes = new byte[20 * 1024 * 1024];
    new Random(83).nextBytes(bytes);
    ObjectKey key = new ObjectKey(DAILY_IMPORTS, "large.bin");
    put(key, bytes, "application/octet-stream");

    try (StoredObject stored = storage().get(key).orElseThrow()) {
      assertThat(stored.length()).isEqualTo(20L * 1024 * 1024);
      assertThat(stored.content().readAllBytes()).isEqualTo(bytes);
    }
  }

  @Test
  public void putLeavesTheCallersStreamOpen() throws IOException {
    boolean[] closed = {false};
    InputStream content =
        new ByteArrayInputStream("open".getBytes(StandardCharsets.UTF_8)) {
          @Override
          public void close() {
            closed[0] = true;
          }
        };

    storage().put(new ObjectKey(DAILY_IMPORTS, "open-stream.txt"), content, 4, "text/plain");

    assertThat(closed[0]).isFalse();
  }

  private void put(ObjectKey key, byte[] bytes, String contentType) {
    storage().put(key, new ByteArrayInputStream(bytes), bytes.length, contentType);
  }

  private byte[] contentOf(ObjectKey key) throws IOException {
    try (StoredObject stored = storage().get(key).orElseThrow()) {
      return stored.content().readAllBytes();
    }
  }
}
