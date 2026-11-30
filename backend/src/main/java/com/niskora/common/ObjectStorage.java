package com.niskora.common;

import java.io.InputStream;
import java.util.Optional;

/**
 * The port to Object Storage, where uploaded files live. Callers see only this interface and its
 * types, never the S3 client behind it.
 */
public interface ObjectStorage {

  /**
   * Stores {@code length} bytes read from {@code content} under {@code key}, replacing whatever the
   * key held. It does not close {@code content}.
   *
   * @throws ObjectStorageException when the file is not stored
   */
  void put(ObjectKey key, InputStream content, long length, String contentType);

  /**
   * The file under {@code key}. It is empty only when nothing is stored under the key. The caller
   * closes the result. A failure while the caller reads {@link StoredObject#content()} surfaces as
   * an {@link java.io.IOException} from that stream, not as an {@link ObjectStorageException}.
   *
   * @throws ObjectStorageException for any other failure while fetching the file
   */
  Optional<StoredObject> get(ObjectKey key);
}
