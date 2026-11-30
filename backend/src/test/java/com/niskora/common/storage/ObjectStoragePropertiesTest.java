package com.niskora.common.storage;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import org.junit.jupiter.api.Test;

/** The settings print without the secret key. */
class ObjectStoragePropertiesTest {

  @Test
  void toStringHidesTheSecretKey() {
    ObjectStorageProperties properties =
        new ObjectStorageProperties(
            URI.create("http://localhost:9000"),
            "us-east-1",
            "niskora-test",
            "the-access-key",
            "the-secret-value");

    assertThat(properties.toString())
        .contains("the-access-key", "secretKey=***")
        .doesNotContain("the-secret-value");
  }
}
