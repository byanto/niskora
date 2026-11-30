package com.niskora.common;

import java.io.Serial;

/** Object Storage could not do what was asked. The message names the key and never a credential. */
public class ObjectStorageException extends RuntimeException {

  @Serial private static final long serialVersionUID = 1L;

  public ObjectStorageException(String message, Throwable cause) {
    super(message, cause);
  }
}
