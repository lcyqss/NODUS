#!/system/bin/sh
BASE=/data/adb/mihomo

validate_config() {
  [ -x "$BASE/mihomo" ] || return 1
  "$BASE/mihomo" -t -d "$BASE" -f "$1" >/dev/null 2>&1
}

# 先备份再跑 ensure_config；配置被 sed 改坏时自动恢复，避免新内核启动失败
cp -f "$BASE/config.yaml" "$BASE/config.yaml.preensure" 2>/dev/null
[ -f "$BASE/ensure_config.sh" ] && sh "$BASE/ensure_config.sh"

if ! validate_config "$BASE/config.yaml"; then
  echo "$(date '+%F %T') invalid config after ensure_config, restoring" >> "$BASE/mihomo.log"
  cp -f "$BASE/config.yaml.preensure" "$BASE/config.yaml" 2>/dev/null
fi

if ! validate_config "$BASE/config.yaml"; then
  for bak in config.yaml.bak.tx config.yaml.bak.auto config.yaml.bak; do
    [ -f "$BASE/$bak" ] || continue
    if validate_config "$BASE/$bak"; then
      cp -f "$BASE/$bak" "$BASE/config.yaml"
      echo "$(date '+%F %T') config restored from $bak" >> "$BASE/mihomo.log"
      break
    fi
  done
fi

BIN=$BASE/mihomo
CFG=$BASE/config.yaml
LOG=$BASE/mihomo.log
if ! pidof mihomo >/dev/null 2>&1; then
  echo "$(date '+%F %T') starting mihomo" >> "$LOG"
  (setsid "$BIN" -d "$BASE" -f "$CFG" </dev/null >>"$LOG" 2>&1 &)
  sleep 2
fi
if ! sh "$BASE/apply.sh"; then
  echo "$(date '+%F %T') apply failed, stopping gateway" >> "$LOG"
  sh "$BASE/stop.sh" >/dev/null 2>&1
  exit 1
fi

pkill -f "$BASE/watchdog.sh" 2>/dev/null
sleep 1
(setsid sh "$BASE/watchdog.sh" </dev/null >/dev/null 2>&1 &)
sleep 1
pgrep -f "$BASE/watchdog.sh" 2>/dev/null | head -1 > "$BASE/watchdog.pid"
echo "$(date '+%F %T') gateway started" >> "$BASE/mihomo.log"