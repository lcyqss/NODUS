#!/system/bin/sh
BASE=/data/adb/mihomo
. "$BASE/common.sh"
CFG=$BASE/config.yaml

case "$1" in
  auto)
    IP_MODE=auto
    if has_v6; then VAL=ipv6-prefer; else VAL=ipv4-prefer; fi ;;
  dual) IP_MODE=dual; VAL="" ;;
  v6)   IP_MODE=v6;   VAL=ipv6-prefer ;;
  v4)   IP_MODE=v4;   VAL=ipv4-prefer ;;
  v6-only) IP_MODE=v6-only; VAL=ipv6 ;;
  v4-only) IP_MODE=v4-only; VAL=ipv4 ;;
  *) echo "用法: $0 auto|dual|v6|v4|v6-only|v4-only"; exit 1 ;;
esac

[ -f "$CFG" ] || { echo "找不到配置"; exit 1; }

cp -f "$CFG" "$CFG.bak.$(date +%s)"
# 1) 清理旧 ip-version：兼容行内 flow 与 SnakeYAML 块状写法，只改 proxies 段
awk '
  function is_top(s) { return s ~ /^[^[:space:]-]/ }
  /^proxies:[[:space:]]*$/ { in_proxies=1; print; next }
  in_proxies && is_top($0) { in_proxies=0 }
  in_proxies {
    if ($0 ~ /^[[:space:]]*ip-version:[[:space:]]*[a-z0-9-]+[[:space:]]*$/) next
    line = $0
    gsub(/ip-version: [a-z0-9-]+, /, "", line)
    gsub(/, ip-version: [a-z0-9-]+/, "", line)
    gsub(/ip-version: [a-z0-9-]+/, "", line)
    gsub(/,[[:space:]]*,/, ",", line)
    gsub(/,[[:space:]]*}/, " }", line)
    print line
    next
  }
  { print }
' "$CFG" > "$CFG.tmp.1" && mv -f "$CFG.tmp.1" "$CFG"

if [ -n "$VAL" ]; then
  # 2) 插入 ip-version：块状在 port 行后追加同缩进字段；flow 在 port: N, 后插入
  awk -v val="$VAL" '
    function indentof(s) { match(s, /^[[:space:]]*/); return substr(s, 1, RLENGTH) }
    function is_top(s) { return s ~ /^[^[:space:]-]/ }
    function insert_flow(s,   out, pos, rest, abs) {
      out = s
      pos = 1
      while (pos <= length(out)) {
        rest = substr(out, pos)
        if (!match(rest, /port: [0-9]+, /)) return out
        abs = pos + RSTART - 1
        if (abs == 1 || substr(out, abs - 1, 1) !~ /[A-Za-z0-9_-]/) {
          return substr(out, 1, abs + RLENGTH - 1) "ip-version: " val ", " substr(out, abs + RLENGTH)
        }
        pos = abs + RLENGTH
      }
      return out
    }
    /^proxies:[[:space:]]*$/ { in_proxies=1; print; next }
    in_proxies && is_top($0) { in_proxies=0 }
    in_proxies {
      if ($0 ~ /^[[:space:]]*port: [0-9]+[[:space:]]*$/) {
        print
        print indentof($0) "ip-version: " val
        next
      }
      print insert_flow($0)
      next
    }
    { print }
  ' "$CFG" > "$CFG.tmp.2" && mv -f "$CFG.tmp.2" "$CFG"
fi

if [ -f "$CONF" ]; then
  if grep -q '^IP_MODE=' "$CONF"; then sed -i "s/^IP_MODE=.*/IP_MODE=$IP_MODE/" "$CONF"; else echo "IP_MODE=$IP_MODE" >> "$CONF"; fi
fi

LABEL="$IP_MODE${VAL:+ ($VAL)}"

# 内核没运行就只落盘，等下次启动生效；运行中优先热重载，失败才重启
if pidof mihomo >/dev/null 2>&1; then
  if reload_core; then
    echo "模式: $LABEL 已热重载"
  else
    echo "模式: $LABEL 热重载失败，重启内核"
    restart_core
  fi
else
  echo "模式: $LABEL 已写入配置（内核未运行）"
fi

ls -t "$CFG".bak.* 2>/dev/null | tail -n +6 | xargs -r rm -f 2>/dev/null
