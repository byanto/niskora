package com.niskora.common.storage;

import java.net.URI;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

/**
 * A real RustFS, the S3-compatible Object Storage of local development, in Testcontainers. The
 * image, pinned to the digest of its multi-architecture index (ENG-53), must be the one in
 * compose.override.yaml, and Renovate moves both in one pull request. The two keys are this test's
 * own, not the ones of the local stack. RustFS reads its root keys from {@code RUSTFS_ACCESS_KEY}
 * and {@code RUSTFS_SECRET_KEY}, serves S3 on port 9000 and answers {@code /health/ready} once it
 * does; {@code /health} answers sooner, while S3 still answers 503.
 */
final class RustFsContainer extends GenericContainer<RustFsContainer> {

  static final String ACCESS_KEY = "niskora";
  static final String SECRET_KEY = "niskora-test-secret";

  private static final int S3_PORT = 9000;

  private static final DockerImageName RUSTFS =
      DockerImageName.parse(
          "rustfs/rustfs:1.0.7@sha256:69bd3c4d8d79b74723bfd68c9fbd9085155d4d4b44a5a136d87502f3075cc68c");

  RustFsContainer() {
    super(RUSTFS);
    withEnv("RUSTFS_ACCESS_KEY", ACCESS_KEY);
    withEnv("RUSTFS_SECRET_KEY", SECRET_KEY);
    withExposedPorts(S3_PORT);
    waitingFor(Wait.forHttp("/health/ready").forPort(S3_PORT).forStatusCode(200));
  }

  URI endpoint() {
    return URI.create("http://" + getHost() + ":" + getMappedPort(S3_PORT));
  }
}
