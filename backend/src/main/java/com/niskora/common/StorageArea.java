package com.niskora.common;

/**
 * The three areas of Object Storage, each one a key prefix inside the single bucket. Daily import
 * files (PLT-22, PLT-25) and history import files (PLT-23) live apart because only {@link
 * #DAILY_IMPORTS} is covered by the lifecycle rule that deletes old files. Photos (FND-25) are kept
 * until they are removed.
 */
public enum StorageArea {
  DAILY_IMPORTS("imports/daily/"),
  HISTORY_IMPORTS("imports/history/"),
  PHOTOS("photos/");

  private final String prefix;

  StorageArea(String prefix) {
    this.prefix = prefix;
  }

  /** The key prefix of this area, ending in a slash. */
  public String prefix() {
    return prefix;
  }
}
