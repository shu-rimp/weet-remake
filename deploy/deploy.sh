#!/usr/bin/env bash
# 서버에서 실행되는 배포 스크립트 (GitHub Actions가 SSH로 호출, 손으로 실행해도 됨)
# 전제: 레포를 ~/weet-remake에 clone했고, deploy/.env를 채워 뒀다
set -euo pipefail

cd "$(dirname "$0")"

# 1) 새 이미지를 빌드하고 컨테이너를 교체한다 (빌드하는 동안은 기존 컨테이너가 계속 응답)
docker compose up -d --build --remove-orphans

# 2) 앱이 실제로 응답할 때까지 기다린다: 뜨지 않으면 배포 실패로 끝내서 Actions에 빨간불이 들어오게
for i in $(seq 1 60); do
  if curl -fsS -o /dev/null http://127.0.0.1:18080/api/classes; then
    echo "배포 완료: $(git rev-parse --short HEAD)"
    # 이전 빌드에서 남은 이미지 정리
    docker image prune -f > /dev/null
    exit 0
  fi
  sleep 2
done

echo "앱이 120초 안에 응답하지 않았어요. 최근 로그:"
docker compose logs --tail 80 app
exit 1
