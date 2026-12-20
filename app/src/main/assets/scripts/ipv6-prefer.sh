#!/system/bin/sh
# 兼容旧入口：统一交给 set-ipver.sh 处理（支持块状/flow YAML 与热重载）
BASE=/data/adb/mihomo
exec sh "$BASE/set-ipver.sh" v6
