#!/usr/bin/env bash
#
# Grafana 대시보드 정의를 저장소와 Grafana 사이에서 주고받는다(MOM-1271).
#
# 대시보드는 grafana/dashboards/<uid>.json에 둔다. 화면에서 고친 내용은 pull로 받아 PR로 올리고,
# 스택을 바꾸거나 대시보드가 사라지면 push로 다시 만든다. 모든 대시보드는 Grafana의
# momens-server 폴더에 둔다.
#
# 사용법:
#   grafana-dashboards.sh pull   폴더의 대시보드를 파일로 내려받는다
#   grafana-dashboards.sh push   파일의 대시보드를 Grafana에 덮어쓴다. 폴더가 없으면 만든다
#
# 환경 변수:
#   GRAFANA_URL     스택 주소. 예: https://<스택>.grafana.net
#   GRAFANA_TOKEN   Editor 역할 service account의 토큰. 저장소에 두지 않는다

set -euo pipefail

readonly FOLDER_UID="momens-server"
readonly FOLDER_TITLE="momens-server"

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
readonly DASHBOARD_DIR="$repo_root/grafana/dashboards"

: "${GRAFANA_URL:?GRAFANA_URL이 필요합니다}"
: "${GRAFANA_TOKEN:?GRAFANA_TOKEN이 필요합니다}"

# 실패하면 Grafana의 오류 본문을 stderr로 보낸다. 호출하는 쪽이 stdout을 버려도 원인이 남는다.
api() {
    local method="$1" path="$2" out
    shift 2
    if ! out="$(curl -sS --fail-with-body -X "$method" \
        -H "Authorization: Bearer $GRAFANA_TOKEN" \
        -H "Content-Type: application/json" \
        "${GRAFANA_URL%/}$path" "$@")"; then
        printf '%s\n' "$out" >&2
        return 1
    fi
    printf '%s\n' "$out"
}

# 받는 도중 멈추면 임시 파일이 남지 않도록 지운다.
tmp=""
trap 'rm -f "$tmp"' EXIT

pull() {
    local uids uid
    mkdir -p "$DASHBOARD_DIR"
    # 명령 치환을 for에 바로 쓰면 검색이 실패해도 빈 목록으로 성공한다. 변수에 받아 실패를 멈춘다.
    uids="$(api GET "/api/search?type=dash-db&folderUIDs=$FOLDER_UID" | jq -r '.[].uid')"
    for uid in $uids; do
        # 받기에 실패해도 기존 파일이 비지 않도록 임시 파일에 받은 뒤 바꾼다.
        tmp="$(mktemp "$DASHBOARD_DIR/.$uid.XXXXXX")"
        # id와 version은 스택마다 다르게 매겨져 diff만 만든다. uid가 대시보드를 식별한다.
        api GET "/api/dashboards/uid/$uid" | jq '.dashboard | del(.id, .version)' > "$tmp"
        chmod 644 "$tmp"
        mv "$tmp" "$DASHBOARD_DIR/$uid.json"
        echo "pulled $uid"
    done
    # pull은 파일을 지우지 않는다. Grafana에서 지운 대시보드는 파일이 남아 다음 push가 되살리므로 알린다.
    [ -n "$uids" ] || echo "Grafana의 $FOLDER_UID 폴더에 대시보드가 없습니다" >&2
    local file
    for file in "$DASHBOARD_DIR"/*.json; do
        [ -e "$file" ] || continue
        uid="$(basename "$file" .json)"
        grep -qxF "$uid" <<< "$uids" || echo "Grafana에 없는 대시보드 파일: ${file#"$repo_root"/}" >&2
    done
}

push() {
    local file uid message
    # Grafana 버전 이력에 어느 커밋을 올렸는지 남긴다.
    message="momens-server $(git -C "$repo_root" describe --always --dirty)"
    if ! api GET "/api/folders/$FOLDER_UID" > /dev/null 2>&1; then
        api POST /api/folders \
            -d "$(jq -n --arg uid "$FOLDER_UID" --arg title "$FOLDER_TITLE" '{uid: $uid, title: $title}')" \
            > /dev/null
        echo "created folder $FOLDER_UID"
    fi
    for file in "$DASHBOARD_DIR"/*.json; do
        uid="$(jq -r '.uid' "$file")"
        jq --arg folder "$FOLDER_UID" --arg message "$message" \
            '{dashboard: (. + {id: null}), folderUid: $folder, overwrite: true, message: $message}' "$file" \
            | api POST /api/dashboards/db --data-binary @- > /dev/null
        echo "pushed $uid"
    done
}

case "${1:-}" in
    pull) pull ;;
    push) push ;;
    *)
        echo "사용법: $0 pull|push" >&2
        exit 2
        ;;
esac
