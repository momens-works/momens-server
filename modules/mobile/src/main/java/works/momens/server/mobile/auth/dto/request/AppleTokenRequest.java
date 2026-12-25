package works.momens.server.mobile.auth.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(description = "모바일 Apple 로그인 요청")
public record AppleTokenRequest(
    @NotBlank
        @Schema(
            description = "Sign in with Apple 인증 과정에서 발급받은 identity token",
            example = "eyJraWQiOiJXNldjT0tC...")
        String identityToken,
    @NotBlank
        @Schema(
            description =
                "Sign in with Apple 인증 과정에서 발급받은 인가 코드입니다. 인가 코드는 한 번만 사용할 수 있으므로, 로그인에 실패하면 Apple 인증을 다시 진행하여 새로운 인가 코드를 발급받아야 합니다.",
            example = "c1a2b3d4e5f6.0.mrtx.AbCd...")
        String authorizationCode,
    @NotBlank
        @Schema(
            description = "Apple 인증 요청 시 생성한 nonce의 원본 값(해시 적용 전)",
            example = "5f0c2b1e-8d3a-4c57-9b6e-2a7d1f4e8c90")
        String nonce,
    @Size(max = 255)
        @Schema(
            description = "Apple에서 전달받은 사용자 이름입니다. 신규 계정 생성 시에만 반영하며, 이름이 없으면 이메일을 이름으로 사용합니다.",
            example = "홍길동",
            nullable = true)
        String name,
    @Size(max = 255)
        @Schema(description = "클라이언트 기기 식별용 표시값", example = "iPhone 15 Pro", nullable = true)
        String device) {}
