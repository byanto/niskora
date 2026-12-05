package com.niskora.namingrulesfixture;

import org.springframework.util.StringUtils;

/**
 * Test fixture for {@code NamingRulesTest}, never production code: a class with no role suffix in a
 * base package that depends on Spring, which the naming rule must reject.
 */
public final class PlainButUsesSpring {

  private PlainButUsesSpring() {}

  public static boolean isBlank(String text) {
    return !StringUtils.hasText(text);
  }
}
