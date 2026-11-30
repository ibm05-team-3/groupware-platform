#!/usr/bin/env bash
# =====================================================================
# 로컬 테스트 전용 JWT 키 만들기 (ES256, P-256)
# 📁 groupware-platform/services/payroll-service/bruno · Git Bash
#   bash scripts/dev-jwt-key.sh
#
# - 만든 키는 .dev-keys/ 에만 저장되고 커밋되지 않는다 (.gitignore).
# - 비밀 키: Bruno가 dev 모드 토큰을 서명할 때 사용
# - 공개 키: payroll-service를 dev-auth 프로필로 띄울 때 DEV_JWT_PUBLIC_KEY 로 넘긴다
# - 배포 환경에서는 절대 쓰지 않는다 (실제 토큰은 user-service가 발급).
# =====================================================================
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p .dev-keys
if [ -f .dev-keys/jwt-dev-private.pem ]; then
  echo "이미 있음: .dev-keys/jwt-dev-private.pem (다시 만들려면 지우고 실행)"
  exit 0
fi
openssl ecparam -name prime256v1 -genkey -noout -out .dev-keys/jwt-dev-private.pem
openssl ec -in .dev-keys/jwt-dev-private.pem -pubout -out .dev-keys/jwt-dev-public.pem
echo "생성 완료"
echo "공개 키 경로: $(pwd)/.dev-keys/jwt-dev-public.pem"
