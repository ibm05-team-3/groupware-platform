#!/usr/bin/env bash
# Bruno local-direct 용 개발 키 만들기 (ES256, P-256)
# 실행: 📁 groupware-platform/services/payroll-service/bruno · Git Bash → bash scripts/dev-jwt-key.sh
# 결과: services/payroll-service/.dev-keys/private.pem, public.pem (커밋 안 함)
#  - private.pem: collection.bru 가 개발 JWT 서명에 사용
#  - public.pem : payroll-service dev-auth 프로필이 DEV_JWT_PUBLIC_KEY 경로로 읽음
set -euo pipefail
cd "$(dirname "$0")/../.."
mkdir -p .dev-keys
if [ -f .dev-keys/private.pem ]; then
  echo "이미 키가 있습니다: $(pwd)/.dev-keys (새로 만들려면 폴더를 지운 뒤 다시 실행)"
else
  openssl ecparam -name prime256v1 -genkey -noout -out .dev-keys/private.pem
  openssl ec -in .dev-keys/private.pem -pubout -out .dev-keys/public.pem
  echo "키를 만들었습니다: $(pwd)/.dev-keys"
fi
if command -v cygpath >/dev/null 2>&1; then P="$(cygpath -m "$(pwd)/.dev-keys/public.pem")"; else P="$(pwd)/.dev-keys/public.pem"; fi
echo "payroll-service 실행 셸에서: export DEV_JWT_PUBLIC_KEY=\"$P\""
