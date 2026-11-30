package com.niskora.common;

import static com.niskora.common.StorageArea.DAILY_IMPORTS;
import static com.niskora.common.StorageArea.HISTORY_IMPORTS;
import static com.niskora.common.StorageArea.PHOTOS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ObjectKeyTest {

  @Test
  void valueIsTheAreaPrefixFollowedByTheName() {
    assertThat(new ObjectKey(DAILY_IMPORTS, "0193a7f2/orders.xlsx").value())
        .isEqualTo("imports/daily/0193a7f2/orders.xlsx");
    assertThat(new ObjectKey(HISTORY_IMPORTS, "0193a7f2/orders.xlsx").value())
        .isEqualTo("imports/history/0193a7f2/orders.xlsx");
    assertThat(new ObjectKey(PHOTOS, "0193a7f2/front.jpg").value())
        .isEqualTo("photos/0193a7f2/front.jpg");
  }

  @ParameterizedTest(name = "\"{0}\" is accepted")
  @ValueSource(strings = {"a", "A-1_b.2", "x/y/z.jpg"})
  void acceptsLettersDigitsDotsDashesAndUnderscoresInSegments(String name) {
    assertThatCode(() -> new ObjectKey(PHOTOS, name)).doesNotThrowAnyException();
  }

  @ParameterizedTest(name = "\"{0}\" is refused")
  @ValueSource(
      strings = {
        "", " ", "/a", "a/", "a//b", "..", "a/../b", ".", ".hidden", "a\\b", "a b", "ä.xlsx", "a?b"
      })
  void refusesANameThatCouldEscapeItsArea(String name) {
    assertThatThrownBy(() -> new ObjectKey(DAILY_IMPORTS, name))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("\"" + name + "\"");
  }

  @Test
  void refusesANameLongerThan512Characters() {
    assertThatCode(() -> new ObjectKey(PHOTOS, "a".repeat(512))).doesNotThrowAnyException();
    assertThatThrownBy(() -> new ObjectKey(PHOTOS, "a".repeat(513)))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
