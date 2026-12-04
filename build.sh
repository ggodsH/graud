#!/usr/bin/env bash
set -e
cd "$(dirname "$0")"
chmod +x ./gradlew
echo "============================================"
echo "  正在构建守卫模组（首次需下载依赖，请耐心等待）"
echo "============================================"
./gradlew build --no-daemon
echo ""
echo "构建成功！"
echo "成品位置：build/libs/guardmod-1.0.0.jar"
echo "把它放进 .minecraft/mods 就能用了。"
