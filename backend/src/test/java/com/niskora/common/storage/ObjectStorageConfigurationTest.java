package com.niskora.common.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.niskora.common.ObjectKey;
import com.niskora.common.ObjectStorage;
import com.niskora.common.StorageArea;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.diagnostics.FailureAnalysis;
import org.springframework.boot.diagnostics.FailureAnalyzer;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.MapPropertySource;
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
    AtomicReference<ObjectStorage> storage = new AtomicReference<>();
    runner
        .withPropertyValues(settings(null, null))
        .run(context -> storage.set(context.getBean(ObjectStorage.class)));

    // The context is closed now. An open client cannot reach the endpoint, which the adapter
    // reports as an ObjectStorageException. A closed one refuses the call before it connects: its
    // connection pool is shut down (observed with SDK 2.59.1), an IllegalStateException.
    assertThatThrownBy(() -> storage.get().get(new ObjectKey(StorageArea.PHOTOS, "p.jpg")))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("Connection pool shut down");
  }

  @Test
  void theMainApplicationYamlAloneStopsTheStartAndNamesAllFiveSettings() {
    // The other tests set the five settings themselves, and the Spring tests load the test
    // application.yaml, so a typo in the main file's niskora.storage block would go unseen. This
    // loads the main file only (the test one sits under config/), with no NISKORA_STORAGE_* set.
    new ApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
        .withUserConfiguration(ObjectStorageConfiguration.class)
        .withInitializer(new ConfigDataApplicationContextInitializer())
        .withPropertyValues("spring.config.location=classpath:/application.yaml")
        .run(context -> {
          assertThat(context).hasFailed();
          String text = failureReport(context.getStartupFailure());
          for (String name : NAMES) {
            assertThat(text).contains(reported(name));
          }
        });
  }

  @Test
  void theMainApplicationYamlReadsTheFiveEnvironmentVariables() {
    // A placeholder resolves from any property source, so these stand in for the environment.
    new ApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
        .withUserConfiguration(ObjectStorageConfiguration.class)
        .withInitializer(new ConfigDataApplicationContextInitializer())
        .withPropertyValues(
            "spring.config.location=classpath:/application.yaml",
            "NISKORA_STORAGE_ENDPOINT=http://localhost:9000",
            "NISKORA_STORAGE_REGION=us-east-1",
            "NISKORA_STORAGE_BUCKET=niskora-test",
            "NISKORA_STORAGE_ACCESS_KEY=test",
            "NISKORA_STORAGE_SECRET_KEY=" + SECRET)
        .run(context -> assertThat(context).hasNotFailed());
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
  @ValueSource(
      strings = {
        "rustfs:9000",
        "ftp://host",
        "http://user@localhost:9000",
        "http://user:hunter2@localhost:9000",
        "http://localhost:99999",
        "http://localhost:65536",
        "http://localhost:0",
        "http://localhost:9000/?q=1",
        "http://localhost:9000/#frag",
        "http://localhost:9000/?q=1#frag"
      })
  void anEndpointThatIsNotAnHttpUrlStopsTheStart(String endpoint) {
    runner
        .withPropertyValues(settings("endpoint", endpoint))
        .run(context -> {
          assertThat(context).hasFailed();
          String text = failureReport(context.getStartupFailure());
          assertThat(text).contains("niskora.storage.endpoint");
          assertThat(text).doesNotContain("hunter2");
        });
  }

  @ParameterizedTest(name = "{0}")
  @ValueSource(strings = {"http://localhost", "https://localhost:65535/base/", "http://[::1]:9000"})
  void anEndpointWithOnlyASchemeHostPortAndPathStarts(String endpoint) {
    runner
        .withPropertyValues(settings("endpoint", endpoint))
        .run(context -> assertThat(context).hasNotFailed());
  }

  @ParameterizedTest(name = "{0} = [{1}]")
  @MethodSource("namesWithSurroundingWhitespace")
  void aSettingWithSurroundingWhitespaceStopsTheStart(String name, String value) {
    runner
        .withInitializer(context ->
            context
                .getEnvironment()
                .getPropertySources()
                .addFirst(
                    new MapPropertySource("untrimmed", Map.of("niskora.storage." + name, value))))
        .withPropertyValues(settings(name, null))
        .run(context -> {
          assertThat(context).hasFailed();
          assertThat(failureReport(context.getStartupFailure())).contains(reported(name));
        });
  }

  static Stream<Arguments> namesWithSurroundingWhitespace() {
    return Stream.of("region", "bucket", "access-key")
        .flatMap(name ->
            Stream.of(" value", "value ", "value\r", "value\n", "\tvalue")
                .map(value -> Arguments.of(name, value)));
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
