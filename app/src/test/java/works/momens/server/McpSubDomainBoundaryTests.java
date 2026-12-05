package works.momens.server;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.library.dependencies.SlicesRuleDefinition;
import java.util.Arrays;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Keeps MCP capability and OAuth layer dependencies explicit within the Gradle module. */
class McpSubDomainBoundaryTests {
  private static final String BASE = "works.momens.server.mcp";
  private final JavaClasses classes = new ClassFileImporter().importPackages(BASE);

  @Test
  @DisplayName("mcp 하위 패키지 사이에 순환 의존이 없다")
  void capabilitiesHaveNoCycles() {
    SlicesRuleDefinition.slices()
        .matching(BASE + ".(*)..")
        .should()
        .beFreeOfCycles()
        .check(classes);
  }

  @Test
  @DisplayName("mcp 하위 패키지는 허용된 방향으로만 의존한다")
  void capabilitiesDependOnlyInAllowedDirections() {
    deny("grant", "oauth", "transport", "configuration", "tools");
    deny("configuration", "oauth", "transport", "grant");
    // OAuth implements the transport's public bearer verifier port.
    deny("oauth", "transport.internal", "grant.internal", "tools");
    deny("tools", "oauth", "grant.internal", "transport.internal");
    deny("transport", "oauth", "grant.internal", "tools");
  }

  @Test
  @DisplayName("oauth application은 어댑터와 HTTP 타입에 의존하지 않고 어댑터끼리도 서로 의존하지 않는다")
  void oauthApplicationDoesNotDependOnAdaptersOrHttpDtos() {
    deny("oauth.application", "oauth.presentation", "oauth.infrastructure");
    deny("oauth.presentation", "oauth.infrastructure");
    deny("oauth.infrastructure", "oauth.presentation");
    noClasses()
        .that()
        .resideInAPackage(BASE + ".oauth.application..")
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage("io.swagger..", "jakarta.servlet..")
        .check(classes);
  }

  private void deny(String source, String... targets) {
    noClasses()
        .that()
        .resideInAPackage(BASE + "." + source + "..")
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage(
            Arrays.stream(targets).map(target -> BASE + "." + target + "..").toArray(String[]::new))
        .check(classes);
  }
}
