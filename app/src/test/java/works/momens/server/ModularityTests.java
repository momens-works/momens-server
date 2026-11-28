package works.momens.server;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

class ModularityTests {

  static final ApplicationModules modules = ApplicationModules.of(MomensServerApplication.class);

  @Test
  @DisplayName("Spring Modulith 모듈 구조 검증을 통과한다")
  void verifiesModuleStructure() {
    modules.verify();
  }
}
