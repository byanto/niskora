package com.niskora.common;

import java.io.IOException;
import java.io.InputStream;

/** A file read from Object Storage. The caller closes it, which closes {@code content}. */
public record StoredObject(InputStream content, long length, String contentType)
    implements AutoCloseable {

  @Override
  public void close() throws IOException {
    content.close();
  }
}
