package com.niskora.common.storage;

import com.niskora.common.ObjectStorage;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Gives the backend its Object Storage, read from the settings in PLT-11. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ObjectStorageProperties.class)
class ObjectStorageConfiguration {

  @Bean
  ObjectStorage objectStorage(ObjectStorageProperties properties) {
    return S3ObjectStorage.create(properties);
  }
}
