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
public record ObjectStorageProperties(
    @NotNull @HttpUrl URI endpoint,
    @NotBlank String region,
    @NotBlank String bucket,
    @NotBlank String accessKey,
    @NotBlank String secretKey) {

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

  /** An absolute URL whose scheme is {@code http} or {@code https}. */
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
              || scheme.toLowerCase(Locale.ROOT).equals("https"));
    }
  }
}
