package com.niskora.common;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** Replaces Object Storage with an in-memory one in a use case test (ENG-34). */
@TestConfiguration(proxyBeanMethods = false)
public class FakeObjectStorageConfiguration {

  @Bean
  @Primary
  InMemoryObjectStorage objectStorage() {
    return new InMemoryObjectStorage();
  }
}
