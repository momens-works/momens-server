package works.momens.server.workspace.invitation;

import java.time.Instant;

/** 초대 인증번호 발송 결과입니다. 인증번호는 초대받은 이메일로만 전달하므로 발송 결과에는 포함하지 않습니다. */
public record SentVerificationCode(Instant expiresAt, Instant resendAvailableAt) {}
