package com.niskora.common;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * The key of one file in Object Storage: an area and a name inside it. The name is one or more
 * segments joined by {@code /}, each starting with a letter or digit and holding only letters,
 * digits, dots, dashes and underscores, at most 512 characters in all. A name that could climb out
 * of its area, such as {@code ..} or a leading {@code /}, is refused here and never reaches Object
 * Storage.
 */
public record ObjectKey(StorageArea area, String name) {

  private static final int MAX_NAME_LENGTH = 512;
  private static final Pattern NAME =
      Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]*(/[A-Za-z0-9][A-Za-z0-9._-]*)*");

  public ObjectKey {
    Objects.requireNonNull(area, "area");
    Objects.requireNonNull(name, "name");
    if (name.length() > MAX_NAME_LENGTH || !NAME.matcher(name).matches()) {
      throw new IllegalArgumentException(
          "An object name is one or more segments joined by '/', each starting with a letter or"
              + " digit and holding only letters, digits, '.', '-' and '_', at most "
              + MAX_NAME_LENGTH
              + " characters in all, but it was \""
              + name
              + "\"");
    }
  }

  /** The full key in the bucket: the area prefix followed by the name. */
  public String value() {
    return area.prefix() + name;
  }
}
