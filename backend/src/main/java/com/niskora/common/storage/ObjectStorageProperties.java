package com.niskora.common.storage;

import java.net.URI;

/**
 * Where Object Storage is and how to sign in to it. The secret key shows as {@code ***} in {@link
 * #toString()}, so a log line or a failure report never prints it.
 */
public record ObjectStorageProperties(
    URI endpoint, String region, String bucket, String accessKey, String secretKey) {

  @Override
  public String toString() {
    return "ObjectStorageProperties[endpoint="
        + endpoint
        + ", region="
        + region
        + ", bucket="
        + bucket
        + ", accessKey="
        + accessKey
        + ", secretKey=***]";
  }
}
