/**
 * Minsu의 공유 LLM 경계.
 *
 * <p>Google Gen AI SDK 구현은 {@code google} 내부 패키지에 격리합니다. 다른 nested module에서는 이 패키지에서 제공하는 계약만
 * 사용합니다.
 */
@ApplicationModule
package works.momens.server.minsu.llm;

import org.springframework.modulith.ApplicationModule;
