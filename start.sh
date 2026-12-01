#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")"
if ! command -v docker >/dev/null || ! docker compose version >/dev/null 2>&1; then
    printf '%s\n' '请先安装 Docker 和 Docker Compose。' >&2
    exit 1
fi

credentials=".runtime/compose.env"
if [[ ! -f "$credentials" ]]; then
    umask 077
    mkdir -p .runtime
    env_tmp=$(mktemp .runtime/compose.env.XXXXXX)
    trap 'rm -f -- "$env_tmp"' EXIT
    random_password() {
        od -An -N 24 -tx1 /dev/urandom | tr -d '[:space:]'
    }
    {
        printf 'SMART_HOME_DB_ROOT_PASSWORD=%s\n' "$(random_password)"
        printf 'SMART_HOME_DB_PASSWORD=%s\n' "$(random_password)"
        printf 'SMART_HOME_ADMIN_PASSWORD=%s\n' "$(random_password)"
        printf 'SMART_HOME_MEMBER_PASSWORD=%s\n' "$(random_password)"
    } > "$env_tmp"
    mv -n -- "$env_tmp" "$credentials"
fi

docker compose --env-file "$credentials" up --build --wait
printf '访问 http://127.0.0.1:%s/\n登录密码保存在 %s\n' "${SMART_HOME_PORT:-8088}" "$credentials"
