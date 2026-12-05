package com.niskora;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * A class with no role suffix in a module's base package is plain code and uses no Spring. Edge
 * code with no role suffix lives in a sub-package, which this test does not check (ENG-96).
 */
class NamingRulesTest {

  private static final List<String> ROLE_SUFFIXES =
      List.of(
          "Controller",
          "Request",
          "Response",
          "Service",
          "Repository",
          "Worker",
          "Reader",
          "Command",
          "Application",
          "Configuration",
          "Properties",
          "Filter",
          "Interceptor",
          "Resolver",
          "Handler",
          "Exception");

  private static final JavaClasses PRODUCTION =
      new ClassFileImporter()
          .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
          .importPackages("com.niskora");

  /** A module's base package. Edge code lives in a sub-package such as {@code common.api}. */
  private static final DescribedPredicate<JavaClass> IN_A_BASE_PACKAGE =
      DescribedPredicate.describe(
          "reside in a module's base package",
          javaClass ->
              javaClass.getPackageName().equals("com.niskora")
                  || javaClass.getPackageName().matches("com\\.niskora\\.[^.]+"));

  private static final DescribedPredicate<JavaClass> HAS_NO_ROLE_SUFFIX =
      DescribedPredicate.describe(
          "have no role suffix",
          javaClass -> {
            JavaClass outermost = javaClass;
            while (outermost.getEnclosingClass().isPresent()) {
              outermost = outermost.getEnclosingClass().get();
            }
            if (outermost.getName().endsWith("package-info")) {
              return false;
            }
            String name = outermost.getSimpleName();
            return ROLE_SUFFIXES.stream().noneMatch(name::endsWith);
          });

  @Test
  void aClassWithNoRoleSuffixDependsOnNoSpring() {
    noClasses()
        .that(IN_A_BASE_PACKAGE)
        .and(HAS_NO_ROLE_SUFFIX)
        .should()
        .dependOnClassesThat()
        .resideInAPackage("org.springframework..")
        .because(
            "a class with no role suffix in a module's base package is plain code; edge code lives in a"
                + " sub-package (ENG-96)")
        .check(PRODUCTION);
  }
}
