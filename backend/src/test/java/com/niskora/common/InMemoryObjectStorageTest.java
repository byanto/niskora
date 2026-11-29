package com.niskora.common;

class InMemoryObjectStorageTest extends ObjectStorageContract {

  // JUnit makes a new test instance per test, so each test gets its own empty Object Storage.
  private final ObjectStorage storage = new InMemoryObjectStorage();

  @Override
  protected ObjectStorage storage() {
    return storage;
  }
}
