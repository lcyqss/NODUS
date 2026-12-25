# NODUS

> 把一台已 root 的 Android 手机变成透明代理网关，让热点与局域网设备共享 mihomo 出口。

**原生 Kotlin + Jetpack Compose · 无 WebView · 无 VPNService · 本地优先**

[![Android](https://img.shields.io/badge/Android-9%2B-3DDC84?logo=android&logoColor=white)](#环境要求)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.x-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Compose](https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4)](https://developer.android.com/jetpack/compose)
[![mihomo](https://img.shields.io/badge/core-mihomo%20v1.19.35-0EA5E9)](https://github.com/MetaCubeX/mihomo)
[![License](https://img.shields.io/badge/license-GPL--3.0-blue)](LICENSE)

> **项目状态：开发 / 灰度测试阶段。** 热点透明代理已完成真机验证；**旁路由模式尚未完成完整验证**，请勿直接用于生产或无人值守环境。详见[测试状态](#测试状态与边界)。

## 核心特色

| 特色 | 说明 |
|---|---|
| **真正的透明网关** | root 直接驱动 mihomo + iptables/ip6tables：IPv4 `REDIRECT`、IPv6 `TPROXY`、QUIC 可选拒绝回落或 UDP TPROXY 代理，无需每台客户端配置代理 |
| **全原生移动端体验** | Jetpack Compose Material 3，浅色 / 深色主题与语义色状态；列表、拓扑图、搜索、底部提示与返回栈完整适配 |
| **多订阅节点池** | 一个「模板订阅」提供规则、DNS、端口和基础策略组，其余订阅默认作为节点源加入共享节点池；支持模板切换、节点源暂停/恢复、默认备用订阅与显式自动故障切换 |
| **策略隔离与按需恢复** | 设备策略（MAC / 标签表达式 / 延迟阈值 / IP 跟随）与域名策略使用独立枝干快照；订阅更新不自动改写策略，节点全不可用时只定向刷新相关订阅来源并指数退避 |
| **远程 Provider 精细化缓存** | `proxy-providers` 按 Provider 独立缓存与刷新，支持 `ETag` / `If-Modified-Since` 条件请求、并发下载、失败保留旧节点、缓存大小与下次刷新时间展示 |
| **规则可视化与命中测试** | 自定义规则拖拽排序、启停、重复/失效检测、模板与 JSON 导入导出；「规则命中测试」按最终规则顺序模拟域名 / IP / 来源 IP 的完整策略路径与最终去向 |
| **连接拓扑与设备识别** | 连接列表、可排序拓扑表、可拖拽缩放拓扑图；设备历史与别名、策略来源标注、空闲连接清理、快捷直连/代理/拦截规则、一键设为/取消直连设备 |
| **诊断与健康中心** | 定时 + 网络变化即时健康检查、最近记录；DNS 查询、规则快照、root 命令追踪、网卡/端口/iptables 计数与配置完整性检查，并可导出 `.zip` 诊断包 |
| **本地数据与备份** | 订阅 URL 默认脱敏、配置备份明文风险提示；备份/恢复覆盖订阅、规则、设备/域名策略、标签、模板与网关参数，恢复后检测缺失缓存并支持一键重新下载 |
| **持续自维护** | 前台服务保活与内核心跳重启、开机自启、快捷设置磁贴、内核/Geo/应用内更新与内核回滚；同版本脚本资源按内容指纹自动刷新 |

## 界面预览

> 截图来自真机热点网关模式，界面中的设备地址、订阅名与节点名称已脱敏。

<table>
  <tr>
    <td align="center" width="50%"><img src="docs/screenshots/overview.png" width="340" alt="首页"><br><sub>首页：运行状态、快捷模式切换、实时流量与今日统计</sub></td>
    <td align="center" width="50%"><img src="docs/screenshots/proxies.png" width="340" alt="代理"><br><sub>代理：模板策略组、节点延迟测速与池节点来源标识</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/rules.png" width="340" alt="分流"><br><sub>分流：设备策略 / 自定义规则 / 域名策略</sub></td>
    <td align="center"><img src="docs/screenshots/connections.png" width="340" alt="连接"><br><sub>连接：设备历史、策略来源与连接入口</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/settings.png" width="340" alt="设置"><br><sub>设置：搜索、网关参数、运行组件与诊断入口</sub></td>
    <td align="center"><img src="docs/screenshots/overview-dark.png" width="340" alt="深色主题"><br><sub>深色主题：完整浅色 / 深色主题适配</sub></td>
  </tr>
</table>

## 功能详解

### 1. 网关与运行模式

- 手机热点 / 局域网透明代理：IPv4 `REDIRECT`、IPv6 `TPROXY`、QUIC 默认拒绝回落 TCP 或可选 TPROXY
- 地址族自动/手动模式、IPv6 拦截、局域网 IPv6 代理、内网直连、UDP/QUIC 代理与全量 UDP 代理（实验）
- 首页快捷切换 `规则 / 全局 / 直连`，实时流量曲线、今日流量、活跃连接与内存占用
- 前台服务常驻通知、开机自启、快捷设置磁贴；内核异常退出自动拉起与退避重试
- 修复 Android netd 冲突的高位 TPROXY fwmark；UDP/IPv6 场景自动补回 `tproxy-port: 7895`

### 2. 订阅、节点与 Provider

- 订阅添加 / 排序 / 暂停 / 更新 / 删除；自动更新失败采用 `5 分钟 → 15 分钟 → 1 小时 → 3 小时` 退避
- 模板订阅决定规则、DNS、端口与基础策略组；所有订阅默认作为节点源进入共享池
- 节点池统一内部别名并附带定义指纹；模板 / 非模板订阅节点均可被普通设备策略组选择
- Provider 级缓存、条件请求、独立刷新周期、单 Provider 刷新、健康检查与缓存统计
- 列表与详情展示本地节点数、Provider 节点数及被设备/域名策略引用数量

### 3. 分流、策略与规则

- **设备策略**：按 MAC、标签表达式、地区、协议、延迟阈值选路，支持回落与 IP 跟随（DHCP 变化自动重建）
- **域名策略**：按域名精确/后缀/关键词匹配，可指定现有策略组或由标签条件选择器选路
- **枝干快照**：设备/域名策略保存已应用节点快照；节点不可用时定向刷新对应订阅，失败进入 `1 / 5 / 15 / 60 分钟` 冷却
- **自定义规则**：类型/目标选择、拖拽排序、启停、重复规则明细（标明与订阅/域名策略重复）、失效目标提示、规则模板、JSON 导入导出
- **规则命中测试**：支持 `DOMAIN / DOMAIN-SUFFIX / DOMAIN-KEYWORD / IP-CIDR / IP-CIDR6 / SRC-IP-CIDR / MATCH`，展示设备策略 / 域名策略 / 规则副本路径与最终去向，并提示无法本地模拟的规则

### 4. 代理、连接与设备

- 代理页：策略组切换、节点搜索、延迟排序、隐藏不可用、收藏置顶、单节点/整组测速、手动选节点
- 节点来源标签：跨订阅节点显示原节点名与来源订阅；收藏使用节点池稳定键，不随定义更新丢失
- 连接页：列表 / 拓扑表 / 拓扑图（展开、拖动、双指缩放）、活跃/空闲筛选、搜索、暂停刷新
- 设备历史与别名、策略来源标注（普通设备 / 设备直连 / 设备策略 / 域名策略 / 未知来源）
- 快捷规则（直连 / 走代理 / 拦截）、设为直连设备 / 取消直连设备、清理空闲连接、自动清理阈值、关闭全部二次确认

### 5. 健康、诊断与隐私

- 运行健康检查：DNS、端口、代理出口 204、TPROXY、IPv6、域名解析、规则加载与组件级检查
- 健康状态区分「正常 / 未就绪 / 异常」，网络与接口变化即时刷新并保存最近记录
- 诊断页：DNS 查询、规则快照抓取、root 命令追踪、接口 / 监听端口 / 规则链计数、策略枝干快照摘要、客户端 IPv6 检查
- 诊断包 `.zip`：运行报告 + 持久化客户端日志；设置页支持设置搜索
- **本地优先**：无账号、无云端服务、无统计上报；订阅、策略与日志均保存在本机

### 6. 更新与维护

- 应用内检查 GitHub Release 更新（包名、版本号、签名校验）
- mihomo 内核在线下载与 SHA-256 校验，支持内核回滚
- GeoIP / GeoSite 手动或定时更新（7 天间隔可调）
- 卸载前一键清理：停止网关、清除规则、删除 `/data/adb/mihomo` 运行目录

## 测试状态与边界

| 能力 | 状态 | 说明 |
|---|---|---|
| 手机热点 + IPv4 `REDIRECT` | ✅ 真机验证 | 热点客户端透明代理 |
| 手机热点 + IPv6 `TPROXY` | ✅ 真机验证 | ULA、v6dns、TPROXY6 |
| UDP / QUIC TPROXY | ✅ 真机验证（实验） | 仅 443 / 全量 UDP 两种模式 |
| 设备策略 / 域名策略 / 策略枝干恢复 | ✅ 真机验证 | MAC / 标签条件、回落、快照与冷却 |
| 多订阅节点池 / 模板切换 / Provider 缓存 | ✅ 真机验证 | 含本地 Provider 条件请求与缓存恢复 |
| 规则命中测试 / 重复检测 / 连接与诊断 | ✅ 真机验证 | 覆盖真实 mihomo `/rules`、`/connections` 数据 |
| 备份 / 恢复 / 应用与内核更新 | ✅ 真机验证 | 含签名校验与缓存缺失处理 |
| **旁路由模式** | ⚠️ **未完整验证** | Wi-Fi 上游、LAN 网关、IPv6 RA 冲突等场景仍需验证 |
| 手机本机应用流量 | 设计边界 | 只代理热点 / LAN 客户端；手机本机浏览器等不经过网关 |

已知限制：

- 必须拥有 root（Magisk / KernelSU 等），不同 root 管理器的 `su` 行为可能不同
- 应用更新必须使用与当前安装包相同的签名密钥，否则 Android 拒绝覆盖安装
- GitHub API 可能被限流或网络不可达；更新失败时请直接访问 Release 页面
- 真机行为受 ROM、热点实现与运营商网络影响，旁路由场景请自行评估风险

## 环境要求

- Android 9+（minSdk 29），arm64 设备
- root 环境（Magisk / KernelSU 等）
- mihomo Android arm64 内核（默认 v1.19.35，已由脚本自动准备 / 随 Release 打包）
- 热点或局域网网络环境

## 安装

1. 从 [GitHub Releases](https://github.com/lcyqss/NODUS/releases/latest) 下载签名 APK 与 `NODUS.apk.sha256`
2. 安装 APK 并授予 root 权限
3. 打开热点（或局域网网关环境），启动 NODUS 网关
4. 添加订阅并选择模板订阅，即可开始分流

详细使用与排障说明可在应用内「设置 → 使用帮助」查看。

## 构建与测试

### 依赖

- JDK 17
- Android SDK Platform 35
- Gradle 8.9（wrapper 已包含）
- 主要依赖：AndroidX / Compose BOM 2024.06 / Material3 / Coroutines / OkHttp 4.12 / SnakeYAML 1.33

### 构建命令

```powershell
# 1. 准备 mihomo 内核二进制
powershell -File scripts/fetch-core.ps1

# 2. Debug 构建
$env:JAVA_HOME = "C:\Program Files\Java\jdk-17"
.\gradlew.bat :app:assembleDebug

# 3. Release 构建（需要 keystore/keystore.properties）
.\gradlew.bat :app:assembleRelease

# 4. 单元测试与截图回归测试（Paparazzi，JVM 运行，无需模拟器）
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :app:verifyPaparazziDebug   # 校验基准图
.\gradlew.bat :app:recordPaparazziDebug   # 更新基准图（app/src/test/snapshots/images）
```

- 当前包含 **155 项 JVM 单元测试**与 Paparazzi 截图回归测试（首页卡片、设置分区、策略卡片浅色 / 深色主题）
- GitHub Actions 在 Release 前运行 `testDebugUnitTest`、`verifyPaparazziDebug` 与 `assembleRelease`
- `keystore/`、`local.properties` 与内核二进制不会提交到仓库

## 项目结构

```text
app/src/main/java/com/mihomo/gateway/
  core/          内核安装、root shell、健康检查、网络诊断、端口与路径常量
  data/
    api/         mihomo REST / WebSocket 客户端
    repo/        订阅、规则、网关控制、Geo、内核更新
    policy/      设备/域名策略、Selector、枝干恢复、规则/策略路径模拟
    catalog/     节点池与 Provider 元数据解析（订阅缓存 + 侧车缓存）
    tags/        节点标签、条件模板、表达式解析与匹配
    backup/      配置与规则备份编解码
    config/      配置编译、文档合并、事务写入与统一应用协调
    store/       设置、规则、设备历史、日志、健康/更新历史持久化
    update/      应用内 APK 更新
  service/       前台服务、网络回调、开机广播、快捷磁贴
  di/            组合根 AppContainer / AppNavigator
  model/         数据模型与编解码
  ui/
    overview/    首页（运行状态 + 流量 + 快捷模式 + 问题中心）
    proxies/     策略组与节点
    rules/       规则列表 / 弹窗 / 导入导出 / 命中测试
    policy/      设备策略（列表 / 编辑 / 设置）
    domain/      域名策略
    connections/ 连接列表、拓扑表与拓扑图
    subscription/订阅管理 / 详情
    settings/    设置（分区 / 弹窗 / 搜索）
    diagnostics/ 诊断快照与诊断包
    logs/        持久化日志
    components/  通用组件与设置行
```

## 应用更新与发布

- 更新入口：`设置 → 关于 → 检查应用更新`
- 发布流程：修改 `versionCode / versionName` → 提交代码 → 打 tag（`vX.Y.Z`）并推送
- GitHub Actions 会校验 tag 与 `versionName` 一致，使用仓库 Secrets 中的签名配置构建 `NODUS.apk` 并附带 `NODUS.apk.sha256`
- 详细流程见 [docs/app-update.md](docs/app-update.md)

## 隐私与数据说明

- 所有订阅、策略、历史与日志数据仅保存在本机应用私有目录
- 订阅链接中可能包含令牌：列表与 Provider 已脱敏，订阅详情默认密文显示并可切换查看
- 备份 JSON 包含明文订阅链接、设备策略与设置，导出/分享前应用会给出风险提示
- 诊断包会包含运行状态与客户端日志；分享前请确认内容

## 文档

| 文档 | 说明 |
|---|---|
| [docs/DESIGN.md](docs/DESIGN.md) | 架构、模块、API 与设计约束 |
| [docs/TESTING.md](docs/TESTING.md) | 测试状态与验证清单 |
| [docs/RULE-MANAGEMENT.md](docs/RULE-MANAGEMENT.md) | 自定义规则设计说明 |
| [docs/app-update.md](docs/app-update.md) | 应用内更新、签名与 GitHub Release 流程 |
| [docs/adr/](docs/adr/) | 架构决策记录（ADR） |

## 版本记录

当前源码版本：**v2.64.1**（versionCode 271）。历史版本见 [Releases](https://github.com/lcyqss/NODUS/releases)。

| 版本 | 主要内容 |
|---|---|
| v2.64.1 | 健康检查历史与「未就绪 / 异常」语义；多订阅节点池与模板订阅架构；设备/域名策略枝干快照、定向刷新与冷却；Provider 级缓存 / 条件请求 / 并发刷新；规则命中测试与重复规则明细；连接策略来源；备份恢复摘要与缺失缓存恢复；诊断包与稳定性修复 |
| v2.64.0 | UI 全面重构与深色主题；首页快捷模式、设置搜索、连接拓扑与设备历史、通知/电池优化引导、内核存活看护、日志与诊断包、更新历史 |
| v2.63.x | TPROXY fwmark 兼容、QUIC/UDP 策略、停止清理、备份恢复修复、应用内更新与发布流水线 |

## 许可证

本项目使用 **GNU General Public License v3.0（GPL-3.0）**，完整文本见 [LICENSE](LICENSE)。

第三方组件：

- [mihomo](https://github.com/MetaCubeX/mihomo) — GPL-3.0
- [meta-rules-dat](https://github.com/MetaCubeX/meta-rules-dat) — 按其仓库声明
