package com.niskora;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.niskora.namingrulesfixture.PlainButUsesSpring;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * A class with no role suffix in a module's base package is plain code and uses no Spring. Domain
 * classes live only in a module's base package, and a sub-package holds edge code only, which this
 * test does not check (ENG-96, ENG-97).
 */
class NamingRulesTest {

  /** The ENG-96 table of role suffixes. It must change together with that table. */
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

  private static final DescribedPredicate<JavaClass> IS_NOT_A_PACKAGE_INFO =
      DescribedPredicate.describe(
          "are not a package-info", javaClass -> !javaClass.getName().endsWith("package-info"));

  /** A nested class takes the role of the class it is nested in, so the outermost class counts. */
  private static final DescribedPredicate<JavaClass> HAS_NO_ROLE_SUFFIX =
      DescribedPredicate.describe(
          "have no role suffix",
          javaClass -> {
            JavaClass outermost = javaClass;
            while (outermost.getEnclosingClass().isPresent()) {
              outermost = outermost.getEnclosingClass().get();
            }
            String name = outermost.getSimpleName();
            return ROLE_SUFFIXES.stream().noneMatch(name::endsWith);
          });

  private static final ArchRule NO_SPRING_WITHOUT_A_ROLE_SUFFIX =
      noClasses()
          .that(IN_A_BASE_PACKAGE)
          .and(IS_NOT_A_PACKAGE_INFO)
          .and(HAS_NO_ROLE_SUFFIX)
          .should()
          .dependOnClassesThat()
          .resideInAPackage("org.springframework..")
          .because(
              "a class with no role suffix in a module's base package is plain code; edge code lives"
                  + " in a sub-package (ENG-96)");

  @Test
  void aClassWithNoRoleSuffixDependsOnNoSpring() {
    NO_SPRING_WITHOUT_A_ROLE_SUFFIX.check(PRODUCTION);
  }

  @Test
  void theRuleFailsAndNamesAClassWithNoRoleSuffixThatDependsOnSpring() {
    JavaClasses fixture = new ClassFileImporter().importClasses(PlainButUsesSpring.class);

    assertThatThrownBy(() -> NO_SPRING_WITHOUT_A_ROLE_SUFFIX.check(fixture))
        .isInstanceOf(AssertionError.class)
        .hasMessageContaining(PlainButUsesSpring.class.getName());
  }
}
