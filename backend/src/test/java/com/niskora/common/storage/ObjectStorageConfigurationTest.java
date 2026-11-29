package com.niskora.common.storage;

import static org.assertj.core.api.Assertions.assertThat;

import com.niskora.common.ObjectStorage;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.diagnostics.FailureAnalysis;
import org.springframework.boot.diagnostics.FailureAnalyzer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.support.SpringFactoriesLoader;
import org.springframework.core.io.support.SpringFactoriesLoader.ArgumentResolver;

/** The five settings, and a backend that will not start without every one of them. */
class ObjectStorageConfigurationTest {

  private static final String SECRET = "s3cr3t-value";

  private static final List<String> NAMES =
      List.of("endpoint", "region", "bucket", "access-key", "secret-key");

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner()
          .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
          .withUserConfiguration(ObjectStorageConfiguration.class);

  static Stream<String> names() {
    return NAMES.stream();
  }

  @Test
  void startsWithEverySettingAndOffersTheObjectStorage() {
    runner
        .withPropertyValues(settings(null, null))
        .run(context -> {
          assertThat(context).hasNotFailed();
          assertThat(context).hasSingleBean(ObjectStorage.class);
          assertThat(context.getBean(ObjectStorage.class)).isInstanceOf(S3ObjectStorage.class);
        });
  }

  @Test
  void theObjectStorageIsClosedWithTheContext() {
    runner
        .withPropertyValues(settings(null, null))
        .run(context -> {
          // "(inferred)" is the @Bean default: Spring calls close() on an AutoCloseable bean.
          assertThat(
                  context
                      .getBeanFactory()
                      .getBeanDefinition("objectStorage")
                      .getDestroyMethodName())
              .isEqualTo("(inferred)");
        });
  }

  @ParameterizedTest(name = "without {0}")
  @MethodSource("names")
  void aMissingSettingStopsTheStart(String name) {
    runner
        .withPropertyValues(settings(name, null))
        .run(context -> {
          assertThat(context).hasFailed();
          assertThat(failureReport(context.getStartupFailure())).contains(reported(name));
        });
  }

  @ParameterizedTest(name = "{0} blank")
  @MethodSource("names")
  void aBlankSettingStopsTheStart(String name) {
    runner
        .withPropertyValues(settings(name, "  "))
        .run(context -> {
          assertThat(context).hasFailed();
          assertThat(failureReport(context.getStartupFailure())).contains(reported(name));
        });
  }

  @ParameterizedTest(name = "{0} as an empty placeholder default")
  @MethodSource("names")
  void anEmptySettingStopsTheStart(String name) {
    runner
        .withPropertyValues(settings(name, ""))
        .run(context -> {
          assertThat(context).hasFailed();
          assertThat(failureReport(context.getStartupFailure())).contains(reported(name));
        });
  }

  @ParameterizedTest(name = "{0}")
  @ValueSource(strings = {"rustfs:9000", "ftp://host"})
  void anEndpointThatIsNotAnHttpUrlStopsTheStart(String endpoint) {
    runner
        .withPropertyValues(settings("endpoint", endpoint))
        .run(context -> {
          assertThat(context).hasFailed();
          assertThat(failureReport(context.getStartupFailure()))
              .contains("niskora.storage.endpoint");
        });
  }

  @Test
  void theSecretKeyIsInNoFailure() {
    runner
        .withPropertyValues(settings("bucket", "  "))
        .withPropertyValues("niskora.storage.secret-key=" + SECRET)
        .run(context -> {
          assertThat(context).hasFailed();
          String text = failureReport(context.getStartupFailure());
          assertThat(text).contains("niskora.storage.bucket");
          assertThat(text).doesNotContain(SECRET);
        });
  }

  /**
   * How Spring Boot's failure report spells a property: the field name, so {@code access-key} shows
   * as {@code niskora.storage.accessKey}. Relaxed binding takes either spelling.
   */
  private static String reported(String name) {
    StringBuilder camel = new StringBuilder("niskora.storage.");
    boolean upper = false;
    for (int index = 0; index < name.length(); index++) {
      char each = name.charAt(index);
      if (each == '-') {
        upper = true;
      } else {
        camel.append(upper ? Character.toUpperCase(each) : each);
        upper = false;
      }
    }
    return camel.toString();
  }

  /** Every setting valid, except that {@code name} gets {@code value}, or is left out when null. */
  private static String[] settings(@Nullable String name, @Nullable String value) {
    List<String> values = new ArrayList<>();
    for (String each : NAMES) {
      String chosen =
          each.equals(name)
              ? value
              : switch (each) {
                case "endpoint" -> "http://localhost:1";
                case "region" -> "us-east-1";
                case "bucket" -> "niskora-test";
                case "access-key" -> "test";
                default -> SECRET;
              };
      if (chosen != null) {
        values.add("niskora.storage." + each + "=" + chosen);
      }
    }
    return values.toArray(String[]::new);
  }

  /**
   * What a person sees when the backend does not start: the stack trace with every cause, then what
   * the first failure analyzer that recognises it prints, as a real start prints only one.
   */
  private static String failureReport(@Nullable Throwable failure) {
    if (failure == null) {
      throw new AssertionError("the context did not fail");
    }
    StringWriter text = new StringWriter();
    failure.printStackTrace(new PrintWriter(text));
    for (FailureAnalyzer analyzer :
        SpringFactoriesLoader.forDefaultResourceLocation(
                ObjectStorageConfigurationTest.class.getClassLoader())
            .load(
                FailureAnalyzer.class,
                ArgumentResolver.of(BeanFactory.class, new DefaultListableBeanFactory())
                    .and(Environment.class, new StandardEnvironment()))) {
      FailureAnalysis analysis = analyzer.analyze(failure);
      if (analysis != null) {
        text.append(analysis.getDescription()).append(analysis.getAction());
        break;
      }
    }
    return text.toString();
  }
}
