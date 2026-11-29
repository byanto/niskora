package com.niskora.common.storage;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.net.URI;
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Where Object Storage is and how to sign in to it (PLT-10, PLT-11). All five settings are
 * required, so a missing or blank one stops the start. The secret key shows as {@code ***} in
 * {@link #toString()}, so a log line or a failure report never prints it.
 */
@Validated
@ConfigurationProperties("niskora.storage")
record ObjectStorageProperties(
    @NotNull @HttpUrl URI endpoint,
    @NotBlank @NoSurroundingWhitespace String region,
    @NotBlank @NoSurroundingWhitespace String bucket,
    @NotBlank @NoSurroundingWhitespace String accessKey,
    // No constraint beyond @NotBlank, on purpose: a failure report prints the rejected value
    // (BindValidationFailureAnalyzer), and for this setting that would print the secret. A stray
    // space or line break in the secret shows up as a failed sign-in instead.
    @NotBlank String secretKey) {

  /**
   * An endpoint with user info is refused here, not by {@link HttpUrl}: a failed constraint prints
   * the rejected value (BindValidationFailureAnalyzer), and this one holds a password. This message
   * names the setting and leaves the value out.
   */
  ObjectStorageProperties {
    if (endpoint != null && endpoint.getRawUserInfo() != null) {
      throw new IllegalArgumentException(
          "niskora.storage.endpoint must not contain user info (user:password@)");
    }
  }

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

  /**
   * An absolute URL whose scheme is {@code http} or {@code https}, with a host, no query or
   * fragment, and a port from 1 to 65535 when it names one.
   */
  @Documented
  @Constraint(validatedBy = HttpUrlValidator.class)
  @Target({ElementType.FIELD, ElementType.METHOD, ElementType.PARAMETER})
  @Retention(RetentionPolicy.RUNTIME)
  @interface HttpUrl {

    String message() default "must be an absolute http or https URL";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
  }

  /** A missing endpoint is {@code @NotNull}'s to report, so this accepts null. */
  static final class HttpUrlValidator implements ConstraintValidator<HttpUrl, @Nullable URI> {

    @Override
    public boolean isValid(@Nullable URI value, ConstraintValidatorContext context) {
      if (value == null) {
        return true;
      }
      String scheme = value.getScheme();
      return scheme != null
          && value.getHost() != null
          && (scheme.toLowerCase(Locale.ROOT).equals("http")
              || scheme.toLowerCase(Locale.ROOT).equals("https"))
          && value.getRawQuery() == null
          && value.getRawFragment() == null
          && (value.getPort() == -1 || (value.getPort() >= 1 && value.getPort() <= 65535));
    }
  }

  /**
   * A value without leading or trailing whitespace, line breaks included. A stray space or carriage
   * return from an environment file passes {@code @NotBlank} and fails only at the first request. A
   * missing value is {@code @NotBlank}'s to report, so this accepts null. The value is not secret,
   * so a failure report may print it.
   */
  @Documented
  @Constraint(validatedBy = NoSurroundingWhitespaceValidator.class)
  @Target({ElementType.FIELD, ElementType.METHOD, ElementType.PARAMETER})
  @Retention(RetentionPolicy.RUNTIME)
  @interface NoSurroundingWhitespace {

    String message() default "must not start or end with whitespace";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
  }

  static final class NoSurroundingWhitespaceValidator
      implements ConstraintValidator<NoSurroundingWhitespace, @Nullable String> {

    @Override
    public boolean isValid(@Nullable String value, ConstraintValidatorContext context) {
      return value == null || value.strip().equals(value);
    }
  }
}
