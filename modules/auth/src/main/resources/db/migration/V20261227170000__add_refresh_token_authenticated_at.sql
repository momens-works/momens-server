-- 배포 중에도 이전 버전의 서버에서 토큰을 정상적으로 발급할 수 있도록 하위 호환성을 보장합니다(MOM-1485).
ALTER TABLE refresh_tokens
    ADD COLUMN authenticated_at TIMESTAMPTZ NOT NULL DEFAULT NOW();

-- 기존 토큰은 최초 로그인 시각을 알 수 없으므로, 동일한 세션 범위에서 확인할 수 있는 가장 이른 토큰 발급 시각을 기준으로 합니다.
UPDATE refresh_tokens token
SET authenticated_at = session.first_issued_at
FROM (
    SELECT user_id, client_type, device, MIN(created_at) AS first_issued_at
    FROM refresh_tokens
    GROUP BY user_id, client_type, device
) session
WHERE token.user_id = session.user_id
  AND token.client_type = session.client_type
  AND token.device IS NOT DISTINCT FROM session.device;
