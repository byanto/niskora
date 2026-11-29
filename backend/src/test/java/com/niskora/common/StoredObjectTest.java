package com.niskora.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import org.junit.jupiter.api.Test;

class StoredObjectTest {

  @Test
  void closingItClosesItsContent() throws IOException {
    boolean[] closed = {false};
    ByteArrayInputStream content =
        new ByteArrayInputStream(new byte[0]) {
          @Override
          public void close() {
            closed[0] = true;
          }
        };

    new StoredObject(content, 0, "text/plain").close();

    assertThat(closed[0]).isTrue();
  }
}
