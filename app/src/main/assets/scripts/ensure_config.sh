#!/system/bin/sh
# 确保网关必需字段存在且取值正确：订阅配置可能把 allow-lan / bind-address 等
# 改成只监听本机的值，导致热点客户端重定向到 7892 失败（连上热点但没网）。
CFG=/data/adb/mihomo/config.yaml
SECRET_VALUE='9062b7e6cee1d259'
[ -f "$CFG" ] || exit 0

set_key() {
  key="$1"; value="$2"
  if grep -q "^$key:" "$CFG"; then
    sed -i "s|^$key:.*|$key: $value|" "$CFG"
  else
    sed -i "1i $key: $value" "$CFG"
  fi
}

set_key external-controller "'127.0.0.1:9090'"
set_key secret "'$SECRET_VALUE'"
set_key redir-port "7892"
set_key mixed-port "7890"
set_key allow-lan "true"
set_key bind-address "'*'"

# UDP/QUIC TPROXY 端口：订阅替换配置后也必须保持，避免热点规则指向未监听端口
CONF=/data/adb/mihomo/gateway.conf
UDP_PROXY_ENABLED=0
IPV6_GATEWAY_ENABLED=0
if [ -f "$CONF" ]; then
  UDP_PROXY_ENABLED=$(grep -m1 '^UDP_PROXY=' "$CONF" 2>/dev/null | cut -d= -f2)
  IPV6_GATEWAY_ENABLED=$(grep -m1 '^IPV6_GATEWAY=' "$CONF" 2>/dev/null | cut -d= -f2)
fi
if [ "$UDP_PROXY_ENABLED" = "1" ] || [ "$IPV6_GATEWAY_ENABLED" = "1" ]; then
  set_key tproxy-port "7895"
fi

grep -q '^external-ui:' "$CFG" || sed -i "/^external-controller:/a external-ui: ui" "$CFG"
# dns 下可能已有 listen（IPv6 网关开启时是 [::]:1053），不能再插一条；只改 dns 段
if ! grep -qE '^[[:space:]]*listen:' "$CFG"; then
  awk '
    function indentof(s) { match(s, /^[[:space:]]*/); return substr(s, 1, RLENGTH) }
    BEGIN { in_dns=0; added=0 }
    /^dns:[[:space:]]*$/ { in_dns=1; print; next }
    in_dns && /^[^[:space:]#]/ { in_dns=0 }
    in_dns && !added && /^[[:space:]]*enable:[[:space:]]*true[[:space:]]*$/ {
      print
      print indentof($0) "listen: 0.0.0.0:1053"
      added=1
      next
    }
    { print }
  ' "$CFG" > "$CFG.tmp" && mv -f "$CFG.tmp" "$CFG"
fi
# 修复历史重复：同时存在 [::] 和 0.0.0.0 时删掉多余的 IPv4 行
if grep -q 'listen: "\[::\]:1053"' "$CFG"; then
  sed -i '/^ *listen: 0\.0\.0\.0:1053$/d' "$CFG"
fi

# fake-ip TTL：默认 1 秒会让客户端频繁重新解析，调大到 60 秒减少 DNS 抖动
# 用 dns 段已有的子项缩进插入（订阅原文 4 空格、模板/dump 后 2 空格）
if ! grep -q 'fake-ip-ttl:' "$CFG"; then
  awk '
    function indentof(s) { match(s, /^[[:space:]]*/); return substr(s, 1, RLENGTH) }
    BEGIN { in_dns=0; added=0 }
    /^dns:[[:space:]]*$/ { in_dns=1; print; next }
    in_dns && /^[^[:space:]#]/ { in_dns=0 }
    in_dns && !added && /^[[:space:]]+[A-Za-z0-9_-]+:/ {
      print indentof($0) "fake-ip-ttl: 60"
      added=1
    }
    { print }
  ' "$CFG" > "$CFG.tmp" && mv -f "$CFG.tmp" "$CFG"
fi

# fallback 改 DoH：UDP 53 经代理容易被节点/UDP 限制拖慢，TLS 443 更稳定
# 注意：结构化配置里 fallback 是 block list，不能只替换首行，否则会留下
# 孤立的 "- https://..." 列表项，导致 YAML 解析失败。
if grep -q '^ *fallback:' "$CFG"; then
  awk '
    function indentof(s) { match(s, /^[[:space:]]*/); return substr(s, 1, RLENGTH) }
    {
      if (skip) {
        if ($0 ~ /^[[:space:]]*-[[:space:]]/) next
        skip = 0
      }
      if ($0 ~ /^[[:space:]]*fallback:/) {
        print indentof($0) "fallback: [\"https://1.1.1.1/dns-query\", \"https://8.8.8.8/dns-query\"]"
        skip = 1
        next
      }
      print
    }
  ' "$CFG" > "$CFG.tmp" && mv "$CFG.tmp" "$CFG"
fi
exit 0
