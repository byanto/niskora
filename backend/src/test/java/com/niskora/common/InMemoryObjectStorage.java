package com.niskora.common;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** An {@link ObjectStorage} that keeps its files in memory, for tests that need no real one. */
public class InMemoryObjectStorage implements ObjectStorage {

  private record Entry(ByteBuffer bytes, String contentType) {}

  private final Map<String, Entry> entries = new ConcurrentHashMap<>();

  @Override
  public void put(ObjectKey key, InputStream content, long length, String contentType) {
    try {
      byte[] bytes = content.readNBytes(Math.toIntExact(length));
      if (bytes.length != length) {
        throw new IOException("Expected " + length + " bytes but read " + bytes.length);
      }
      entries.put(key.value(), new Entry(ByteBuffer.wrap(bytes), contentType));
    } catch (IOException | ArithmeticException e) {
      throw new ObjectStorageException("Could not store " + key.value(), e);
    }
  }

  @Override
  public Optional<StoredObject> get(ObjectKey key) {
    return Optional.ofNullable(entries.get(key.value()))
        .map(entry ->
            new StoredObject(
                new ByteArrayInputStream(entry.bytes().array()),
                entry.bytes().capacity(),
                entry.contentType()));
  }
}
