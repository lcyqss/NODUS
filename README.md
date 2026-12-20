# NODUS

把一台已 root 的 Android 手机变成透明代理网关：热点客户端和局域网设备共享 mihomo 出口。

> **项目状态：开发 / 灰度测试阶段。**
> 热点模式已在真机验证；**旁路由模式尚未完成完整测试**，不要直接用于生产或无人值守环境。使用前请先阅读[测试状态](#测试状态)和[已知限制](#已知限制)。

- 内核：[mihomo](https://github.com/MetaCubeX/mihomo)（当前默认 v1.19.35）
- 形态：原生 Kotlin + Jetpack Compose，root 直连，无 WebView / 无 `VpnService`
- 更新：GitHub Release 应用内检查 / 手动下载安装
- 仓库：<https://github.com/lcyqss/NODUS>

## 下载

签名 APK 从 GitHub Releases 获取：

<https://github.com/lcyqss/NODUS/releases/latest>

当前版本：**v2.64.0**（versionCode 270）。

## 界面预览

> 截图来自真机（手机热点网关模式）。设备 MAC、局域网 IP、订阅名与节点名已打码。

<table>
  <tr>
    <td align="center" width="50%"><img src="docs/screenshots/overview.png" width="340" alt="首页"><br><sub>首页：运行总览、快捷模式切换、实时流量与今日统计</sub></td>
    <td align="center" width="50%"><img src="docs/screenshots/proxies.png" width="340" alt="代理"><br><sub>代理：订阅管理、策略组筛选、节点延迟与测速</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/rules.png" width="340" alt="分流"><br><sub>分流：设备策略 / 自定义规则 / 域名策略</sub></td>
    <td align="center"><img src="docs/screenshots/connections.png" width="340" alt="连接拓扑"><br><sub>连接：列表 / 拓扑表 / 可折叠拓扑图与设备历史</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/settings.png" width="340" alt="设置"><br><sub>设置：搜索、网关参数、运行组件与诊断入口</sub></td>
    <td align="center"><img src="docs/screenshots/overview-dark.png" width="340" alt="深色主题"><br><sub>深色主题：完整主题色与状态语义色适配</sub></td>
  </tr>
</table>

## 测试状态

| 模式 / 功能 | 状态 | 说明 |
|---|---|---|
| 手机热点 + IPv4 / iptables REDIRECT | 已真机验证 | 热点客户端透明代理 |
| 手机热点 + IPv6 / TPROXY | 已真机验证 | ULA、v6dns、TPROXY6 |
| UDP / QUIC TPROXY | 已真机验证（实验） | 仅 443 / 全量 UDP 两种模式 |
| 设备策略（MAC / 标签条件） | 已真机验证 | 每设备 listener 与子规则 |
| 域名策略 | 已真机验证 | 按域名与条件选择节点/回落策略 |
| TPROXY fwmark 与 Android netd 兼容 | 已真机验证 | 使用高位 `0x800000`，修复误劫持本机服务访问的问题 |
| 手机本机应用流量范围 | 已真机验证 | 浏览器 / 本机 IPTV 服务等本机流量直连，不经 NODUS；只有热点/局域网客户端流量进入网关 |
| root 持久 shell | 已真机验证 | 复用单个 `su -c sh` |
| Geo / 内核更新 | 已真机验证 | GitHub 下载与 SHA256 校验，支持内核回退 |
| 应用内 APK 更新 | 已真机验证 | GitHub Release + 签名校验，可覆盖安装 |
| **旁路由模式** | **未完整测试** | Wi-Fi 上游、LAN 网关、IPv6 RA 冲突等场景需继续验证 |

旁路由模式的问题优先记录到 [docs/BACKLOG.md](docs/BACKLOG.md)，不要在未验证的情况下默认可用。

## 功能

### 网关与代理

- Android 热点 / 局域网透明代理：IPv4 REDIRECT、IPv6 TPROXY、QUIC 默认拒绝回落 TCP 或可选 TPROXY 代理
- 内网直连、IPv6 拦截、局域网 IPv6 代理、UDP 代理（仅 443 / 全量 UDP）
- 网关接口手动指定或自动检测（热点 / LAN 网卡）
- 首页快捷切换运行模式（规则 / 全局 / 直连），实时流量曲线与今日/当前连接统计
- 前台服务常驻通知、开机自启、快捷设置磁贴
- 内核存活性看护：异常退出自动拉起并退避重试，网络恢复后自动刷新健康状态
- 通知权限 / 电池优化白名单引导与使用帮助

### 订阅、节点与分流

- 多订阅管理：添加、切换、删除、手动/自动更新，切换与更新失败保留缓存并可回滚
- 订阅自动更新失败持久化展示；订阅 URL 在列表与 Provider 中脱敏
- `proxy-providers` 订阅通过内核 API 补齐节点目录，订阅详情支持 Provider 节点数与健康检查
- 节点页：策略组筛选、搜索、延迟排序、收藏置顶、隐藏不可用、单节点测速与整组测速
- 设备策略：按 MAC / 标签表达式 / 延迟等条件选择节点，支持回落与 IP 跟随
- 域名策略：按域名与条件选择节点 / 回落策略，支持排序、启停与模板
- 自定义规则：类型/目标选择、拖拽排序、启停、重复检测、目标失效提示、规则模板
- 规则 JSON 导入 / 导出（追加或覆盖导入）；订阅规则搜索与类型筛选

### 连接、备份与诊断

- 连接页：列表 / 拓扑表 / 可折叠拓扑图，活跃/空闲拆分，过滤、搜索、暂停刷新
- 设备历史、设备别名与流量摘要持久化；清理空闲连接、自动清理阈值、关闭全部二次确认
- 连接快捷规则：从连接直接添加「直连 / 走代理 / 拦截」规则，或跳转到设备策略
- 配置备份：分享文本、导出 JSON 文件、从文件/剪贴板恢复；设备策略独立备份与合并/覆盖导入
- 运行健康检查：DNS、端口、代理、TPROXY、IPv6、规则加载，定时/网络变化自动检查并记录结果
- 诊断：DNS 查询、内核操作、规则快照、root 命令记录、Geo/内核/应用更新历史
- 客户端日志持久化（限制行数与文件大小），诊断包 `.zip` 同时导出报告与日志
- 设置搜索、应用更新、内核回滚、Geo 数据管理与卸载前清理

### 功能边界

| 模块 | 已实现 | 备注 |
|---|---|---|
| 热点网关 | IPv4 REDIRECT / IPv6 TPROXY | 真机验证 |
| 旁路由网关 | 基础脚本入口 | **未完整验证** |
| DNS | mihomo 1053 + v6dns | 热点场景验证 |
| 设备策略 | MAC、标签表达式、延迟、IP 跟随 | 真机验证 |
| 域名策略 | 域名规则、节点/回落与条件 | 真机验证 |
| 分流规则 | 自定义 / 订阅 / 导入导出 | 真机验证 |
| 内核更新 | mihomo release + SHA256 + 回滚 | 真机验证 |
| Geo 更新 | GeoIP / GeoSite + SHA256 | 真机验证 |
| 应用更新 | GitHub Release + APK 校验 | 已验证签名一致、可覆盖安装 |
| 诊断 | 日志、健康检查、规则快照、诊断包 | 真机验证 |
| 本机应用流量 | 不经过 NODUS | 浏览器 / 本机服务走 Android 默认网络；仅客户端流量进入网关 |

## 代码结构

```text
app/src/main/java/com/mihomo/gateway/
  core/          内核安装、root shell、健康检查、端口与路径常量（AppConfig）
  data/
    api/         mihomo REST / WebSocket 客户端
    repo/        订阅、规则、网关控制、Geo、内核更新
    policy/      设备策略 / 域名策略解析与配置写入
    catalog/     节点目录（订阅缓存 + Provider API 补齐）
    tags/        节点标签、条件模板、表达式解析与匹配
    backup/      配置与规则备份编解码（BackupCodec / RuleExportCodec）
    store/       设置、规则、设备历史、日志、更新历史持久化
    update/      应用内 APK 更新
  service/       前台服务、网络回调、快捷磁贴
  di/            组合根 AppContainer
  model/         数据模型与编解码
  ui/
    overview/    首页（运行状态 + 流量 + 快速模式）
    proxies/     策略组与节点
    rules/       分流 → 规则（列表 / 弹窗 / 导入导出）
    policy/      设备策略（列表 / 编辑 / 设置页）
    domain/      域名策略
    connections/ 连接列表、拓扑表与拓扑图
    subscription/订阅管理
    settings/    设置（分区 / 弹窗 / 搜索）
    diagnostics/ 诊断快照与诊断包
    logs/        持久化日志
    components/  通用组件与设置行
```

## 依赖

### 运行时依赖

- Android 9+（minSdk 29），arm64
- root：Magisk / KernelSU 等
- mihomo Android arm64 二进制（默认 v1.19.35，首次安装解压到 `/data/adb/mihomo`）
- GeoIP.dat / GeoSite.dat（随 APK 打包，可从官方源更新）
- 热点或局域网网络环境

### 构建依赖

| 依赖 | 版本 | 用途 |
|---|---|---|
| JDK | 17 | 编译 |
| Android SDK | 35 | 编译 / 目标版本 |
| Gradle | 8.9 | 构建（wrapper 已包含） |
| AndroidX Core KTX | 1.13.1 | Android 基础 |
| Activity Compose | 1.9.0 | Compose 宿主 |
| Lifecycle | 2.8.3 | ViewModel / 生命周期 |
| Compose BOM | 2024.06.00 | UI |
| Material3 | BOM 管理 | UI 组件 |
| Kotlin Coroutines | 1.8.1 | 异步 |
| OkHttp | 4.12.0 | GitHub / 内核 / Geo 网络请求 |
| SnakeYAML | 1.33 | 配置处理 |

### 外部项目

| 项目 | 用途 | 许可证 |
|---|---|---|
| [mihomo](https://github.com/MetaCubeX/mihomo) | 代理内核 | GPL-3.0 |
| [meta-rules-dat](https://github.com/MetaCubeX/meta-rules-dat) | GeoIP / GeoSite 数据 | 按其仓库声明 |

## 环境要求

- Android 9+（minSdk 29），arm64 设备
- Magisk / KernelSU 等 root 环境
- JDK 17
- Android SDK 35
- Gradle 8.9（仓库已包含 wrapper）

## 构建

```powershell
# 1. 准备 mihomo 内核二进制
powershell -File scripts/fetch-core.ps1

# 2. Debug
$env:JAVA_HOME = "C:\Program Files\Java\jdk-17"
.\gradlew.bat :app:assembleDebug

# 3. Release（需要 keystore/keystore.properties）
.\gradlew.bat :app:assembleRelease

# 4. 单元测试与 UI 截图 / Golden 测试（Paparazzi，JVM 运行，无需模拟器）
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :app:verifyPaparazziDebug   # 校验基准图
.\gradlew.bat :app:recordPaparazziDebug   # 更新基准图（app/src/test/snapshots/images）
```

Paparazzi 需要本机安装 Android SDK Platform 35（`ANDROID_HOME` 或 `local.properties` 中的 `sdk.dir`）。
UI 截图测试覆盖首页组件卡片、设置分区、策略卡片的浅色/深色主题，基准图位于 `app/src/test/snapshots/images/`。当前包含 80 个 JVM 单元测试与截图回归测试。

Release 产物：

```text
app/build/outputs/apk/release/app-release.apk
```

`keystore/`、`local.properties` 和内核二进制不会提交到仓库。

## 运行布局

```text
/data/adb/mihomo/
├── mihomo              内核二进制
├── config.yaml         当前配置
├── gateway.conf        网关参数
├── *.sh                启停、规则、模式切换脚本
└── mihomo.log          内核日志
```

清理运行数据：

```text
App：设置 → 运行组件 → 维护 → 清理运行数据
```

或手动：

```sh
sh /data/adb/mihomo/cleanup.sh
rm -rf /data/adb/mihomo
```

## 应用更新与发布

更新入口：

```text
设置 → 关于 → 检查应用更新
```

行为：

- 应用启动后每天最多自动检查一次
- 有新版本时首页显示提示条
- 用户手动下载并安装
- 安装前校验包名、版本号和签名

发布流程：

```bash
# 1. 修改 versionCode / versionName
# 2. 提交代码
# 3. 打 tag 并推送
git tag v2.64.0
git push origin v2.64.0
```

GitHub Actions 会校验 tag 与 `versionName` 一致，使用仓库 Secrets 中的签名文件构建 `NODUS.apk`，并在 Release 中附带 `NODUS.apk.sha256`。

需要的 Secrets：

```text
KEYSTORE_BASE64
KEYSTORE_STORE_PASSWORD
KEYSTORE_KEY_ALIAS
KEYSTORE_KEY_PASSWORD
```

详细步骤见 [docs/app-update.md](docs/app-update.md)。

## 已知限制

- **旁路由模式尚未完整测试**，网络拓扑、上游 RA、IPv6 转发可能与热点模式不同。
- 必须使用 root；不同 root 管理器的 `su` 行为和授权提示可能不同。
- 仅接管热点 / LAN 客户端流量；手机自身浏览器、本机服务等不经过 NODUS（未实现 TUN / VpnService / 系统代理）。
- 应用更新必须使用与当前安装包相同的签名密钥，否则 Android 会拒绝覆盖安装。
- GitHub API 可能被限流或网络不可达；更新失败时请直接访问 Release 页面。
- 当前更新检查要求仓库和 Release 可匿名访问。
- 真机行为受 ROM、热点实现和运营商网络影响，不能只依据模拟器或单台设备判断。

## 许可证

本项目使用 **GNU General Public License v3.0**（GPL-3.0）。

原因：

- 项目分发/集成 GPL-3.0 的 mihomo 内核
- 选择 GPL-3.0 可以避免应用代码与内核组合分发时的许可证冲突
- 源码公开后，任何分发修改版的人都应继续提供对应源码

完整文本见 [LICENSE](LICENSE)。

## 文档

| 文档 | 说明 |
|---|---|
| [docs/DESIGN.md](docs/DESIGN.md) | 架构、模块、API 与约束 |
| [docs/BACKLOG.md](docs/BACKLOG.md) | 待办、已知问题和未测试项 |
| [docs/TESTING.md](docs/TESTING.md) | 热点 / 旁路由测试状态与验证清单 |
| [docs/app-update.md](docs/app-update.md) | 应用内更新、签名和 GitHub Release 流程 |
| [docs/adr/](docs/adr/) | 架构决策记录 |

## 版本

当前版本：**v2.64.0**（versionCode 270）。

近期变更：

| 版本 | 内容 |
|---|---|
| v2.64.0 | UI 重构与精简：统一主题色/卡片/导航与深色模式，首页 Hero + 快捷运行模式，简化主页面标题，拓扑图默认折叠策略组并重做操作区；新增设置搜索、订阅 Provider 节点补齐与健康检查、订阅失败持久化、设备历史/别名与连接快捷规则、规则 JSON 导入导出与目标失效提示、通知/电池优化引导、使用帮助、网关接口选择、内核存活看护与自动健康检查、日志持久化与诊断包 zip、Geo/内核/应用更新历史；修复 TPROXY fwmark 低位与 Android netd 冲突（`0x1` → `0x800000`）导致的本机服务访问问题；测试扩展至 80 项并新增 Paparazzi 截图基准 |
| v2.63.3 | 共享持久底部提示、规则页/设置页反馈优化、清理运行数据后保持网关停止、资产刷新保留已安装内核 |
| v2.63.2 | 新应用图标；连接页活跃/空闲拆分、清理空闲、关闭全部二次确认、拓扑折叠/展开；QUIC 默认回落 TCP 并可选 TPROXY 代理；DNS fallback 改 DoH、fake-IP TTL 60；TCP MSS clamp、apply 串行锁、停止网关清理 mangle；诊断新增节点延迟/QUIC/DNS 指标；备份覆盖内网直连、UDP 代理与自动清理 |
| v2.63.1 | 修复运行模式不持久化、恢复备份顺序、停止网关改写 IPv6 拦截、策略子规则不更新、DIRECT 模式 fake-IP 断网；新增客户端 IPv6 诊断与备份运行模式 |
| v2.63.0 | 结构优化：备份 schema 测试、常量集中化、设备策略 / 规则 / 设置页文件拆分；修复恢复备份后规则状态不同步与订阅缓存缺失 |
| v2.61.9 | 应用内更新、GitHub Release、GitHub Actions |
| v2.61.7 | 设备策略样式、策略设置返回修复 |
| v2.61.6 | 设备策略改为纯列表，设置独立入口 |
| v2.61.3 | 设备策略直接嵌入分流页 |
| v2.61.0 | 回滚 IPv6 DNS 实验，修复配置损坏 |
| v2.59.8 | 持久化 root shell |
