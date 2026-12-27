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
| **真正的透明网关** | root 直接驱动 mihomo + iptables/ip6tables：IPv4 `REDIRECT`、IPv6 `TPROXY`、QUIC 可选拒绝回落或 UDP TPROXY，客户端无需配置代理 |
| **设备策略（按 MAC 独立分流）** | 每台设备独立连接模式（全局 / 规则 / 直连）、标签条件、优先与回落条件、延迟阈值、调度间隔和 IP 跟随 |
| **域名策略（按域名独立分流）** | 精确 / 后缀 / 关键词匹配，可指向现有策略组、节点、DIRECT/REJECT，或使用标签条件选择器；支持回落、延迟阈值与域名重叠检测 |
| **多重节点回落** | 策略组原生回落 + 设备/域名策略优先/回落条件 + 延迟阈值切换回落组 + 模板订阅自动故障切换，四层独立工作 |
| **多订阅共享节点池** | 模板订阅提供规则、DNS、端口和基础策略组，其他订阅作为节点源加入共享节点池；节点使用稳定身份与内部别名，收藏跨更新不丢失 |
| **规则与策略可视化** | 自定义规则拖拽排序、启停、重复/失效检测、导入导出；规则命中测试可模拟域名/IP 经过设备策略、域名策略与规则后的完整路径 |
| **连接拓扑与设备识别** | 连接列表 / 拓扑表 / 拓扑图；设备历史与别名、策略来源标注、快捷直连/代理/拦截、设为直连设备、空闲连接清理 |
| **诊断与健康中心** | 定时与网络变化即时健康检查、DNS 查询、规则快照、root 命令追踪、客户端 IPv6 检查、日志与 `.zip` 诊断包 |
| **本地数据与可恢复备份** | 订阅 URL 默认脱敏；完整配置备份/恢复覆盖订阅、规则、设备/域名策略、标签、模板与设置；恢复后检测缺失缓存并可一键重下 |
| **持续自维护** | 前台服务保活、内核心跳重启、开机自启、快捷设置磁贴、内核/Geo/应用更新、内核回滚与脚本资源指纹刷新 |

## 软件特有功能

### 1. 设备策略：按设备身份编排出口

设备策略不是简单的“某个 IP 走代理”，而是以 **设备 MAC 为身份** 的完整策略单元：

- **设备身份识别**：通过局域网设备发现、历史记录、ARP / 邻居表解析设备；可选择设备列表或手动填写 MAC
- **连接模式**
  - `全局`：该设备全部流量走设备策略组
  - `规则`：优先遵循首页规则，未命中规则时走设备策略组
  - `直连`：该设备全部流量直连，不使用代理
- **优先条件 / 回落条件**：两个独立的条件树，优先条件匹配失败或节点不可用时自动进入回落组
- **标签表达式**：支持地区标签、自定义包含/排除标签、`且 / 或 / 取反` 与嵌套子组
- **延迟阈值与调度**：可限制节点最大延迟，并按策略独立设置调度间隔或继承全局间隔
- **IP 跟随**：设备通过 DHCP 或重连更换 IP 后，自动重建 `SRC-IP-CIDR` 规则并热重载
- **设备直连快捷操作**：从连接详情一键设为直连设备，自动写入设备策略且保留原有条件
- **枝干快照隔离**：策略保存已应用节点快照；其他订阅更新不会擅自改写既有策略，节点失效时可定向刷新相关来源

### 2. 域名策略：按域名选择节点或条件树

域名策略只对普通设备生效，通过 `SUB-RULE` 隔离，不影响已经绑定的设备策略：

- **域名匹配类型**：`DOMAIN` 精确、`DOMAIN-SUFFIX` 后缀、`DOMAIN-KEYWORD` 关键词
- **两种目标模式**
  - `现有策略组 / 节点`：直接指定已有策略组、节点或 `DIRECT / REJECT`
  - `标签条件`：使用与设备策略一致的可视化条件构建器选择优先与回落节点
- **Google / Gemini 多域预设**：一键补充主域名与辅助域名，适合为 AI 服务单独指定节点
- **域名重叠提示**：多个策略覆盖同一域名时显示冲突提示，便于整理规则
- **延迟阈值与调度**：可按策略限制最大延迟并设置定时探测间隔
- **枝干快照与冷却**：节点失效时只刷新相关订阅来源，失败后按 `1 / 5 / 15 / 60 分钟` 退避

### 3. 节点回落与故障转移

NODUS 把“回落”做成多层能力，而不是只依赖 mihomo 的单一策略组：

1. **策略组原生回落**
   - 模板订阅的 `url-test / fallback / load-balance` 策略组照常生效
   - 节点测速、延迟排序、隐藏不可用与收藏置顶辅助手动选择

2. **设备 / 域名策略优先与回落条件**
   - 每条策略可分别配置 `优先条件` 与 `回落条件`
   - 优先条件没有命中任何节点时自动使用回落组
   - 优先组与回落组由独立 `Selector` 组生成，支持手动锁定到固定节点

3. **延迟阈值切换**
   - 策略可设置最大延迟阈值与调度间隔
   - 调度器评估优先组延迟超过阈值时，自动把根组切换到回落组；恢复后切回优先组

4. **模板订阅级故障切换**
   - 可为当前模板设置「默认备用订阅」并开启故障切换
   - 模板订阅更新或应用失败时，自动切换到默认备用，原模板保留为备用便于回滚

5. **分支快照与定向刷新**
   - 设备 / 域名策略使用枝干快照保存已应用节点定义
   - 订阅更新后策略不自动跳跃；节点池变化时可按策略刷新快照
   - 节点不可用时按退避周期检测，避免反复重建配置

### 4. 节点标签、条件模板与条件构建器

- **地区标签预设**：内置常用地区标签，支持一键恢复默认
- **自定义标签**：通过包含关键词（OR）与排除关键词（NOT）匹配节点
- **可视化条件树**：支持嵌套子组、`且 / 或 / 取反`、标签芯片与空组提示
- **高级表达式模式**：可视化条件与表达式文本可相互转换
- **条件模板**：可将当前条件保存为模板，供其它设备策略或域名策略复用；支持重命名、排序与删除
- **命中预览**：条件编辑时实时显示命中节点数，并可展开查看/跳转到具体节点

### 5. 多订阅节点池与模板订阅

- **模板订阅**：决定规则、DNS、端口、TUN / 基础策略组骨架
- **节点源订阅**：可同时启用多个订阅作为共享节点池来源，并单独暂停/恢复
- **稳定节点身份**：节点以“订阅 ID + 原始节点名”作为收藏与快照键；内部配置名带定义指纹，解决重名与旧枝干兼容
- **Provider 精细化缓存**：
  - 每个 `proxy-provider` 独立缓存
  - 支持 `ETag` / `If-Modified-Since` 条件请求
  - 并发刷新、失败保留旧节点、缓存大小 / 更新时间 / 下次刷新展示
  - 支持单 Provider 手动刷新与健康检查
- **模板切换与故障转移**：切换模板后重新编译配置；设备/域名策略枝干快照可保留旧节点定义

### 6. 规则管理、冲突检测与命中测试

- **自定义规则**：`DOMAIN`、`DOMAIN-SUFFIX`、`DOMAIN-KEYWORD`、`IP-CIDR`、`IP-CIDR6`、`SRC-IP-CIDR` 等
- **拖拽排序**：规则行紧凑展示，支持拖拽调整顺序、启停、编辑、删除
- **重复与冲突检测**：检测自定义规则内部重复，以及和订阅规则、域名策略的重叠
- **失效目标提示**：目标节点不存在或被移除时标红提醒
- **模板与导入导出**：内置规则模板，支持 JSON 追加/覆盖导入导出
- **规则命中测试**：模拟域名、客户端 IP、客户端 MAC 的完整命中路径，显示设备策略 / 域名策略 / 规则副本路径与最终去向

### 7. 连接拓扑与设备观测

- **三种视图**：列表 / 拓扑表 / 拓扑图
- **拓扑图**：
  - 分层节点树：根 → 策略组 → 节点 → 规则 → 设备 → 端口
  - 点击节点展开/折叠，长按拖动平移，双指缩放
  - 独立的节点展开/收起、端口展开/收起与适配视图工具栏
- **设备识别**：最近设备 Chips、在线状态、设备流量、长按重命名设备别名
- **连接详情**：源地址、MAC、目标地址、网络类型、策略来源、规则、链路、持续时间
- **快捷操作**：直连 / 走代理 / 拦截快捷规则、设备策略跳转、一键设为/取消直连设备
- **连接维护**：清理空闲连接、自动清理开关与触发阈值、关闭全部连接

### 8. 透明网关与移动端原生体验

- IPv4 `REDIRECT` + IPv6 `TPROXY` + 可选 QUIC UDP TPROXY
- 修复 Android netd 冲突的高位 TPROXY fwmark
- IPv6 网关：ULA / RA / DHCPv6 DNS / 邻居发现与客户端 IPv6 能力检测
- 前台服务保活、内核 watchdog、内核异常自动拉起与退避
- 原生 Compose 界面：首页 / 节点 / 分流 / 连接 / 设置五个 Tab；节点页拆分「代理 / 订阅」；设置页分为「运行 / 应用 / 诊断」三段

## 典型使用场景

| 场景 | 使用方式 |
|---|---|
| 给客厅电视固定走日本节点 | 连接页找到设备 → 设为直连或新建设备策略 → 优先条件选择「日本」标签，回落条件选择「香港」或全部节点 |
| 让 Google / Gemini 单独走指定节点 | 分流 → 域名策略 → 目标模式选择「现有策略组/节点」或「标签条件」→ 添加 Google 服务域名预设 |
| 主订阅更新失败自动切备用 | 节点 → 订阅 → 将另一订阅设为「默认备用」→ 开启模板故障切换 |
| 组织多个机场节点并避免重名 | 添加多个订阅并启用为节点源 → 模板订阅负责规则 → 节点池自动按订阅与定义指纹区分节点 |
| 网络变化后策略自动恢复 | 开启 IP 跟随与健康检查 → 设备 IP 变化后自动重建规则，健康状态与历史在设置 → 诊断中查看 |
| 排查某域名为什么走了错误线路 | 分流 → 规则 → 命中测试，输入域名 / IP / MAC 查看完整策略路径 |

## 界面预览

> 以下截图来自 Android 测试手机实拍，覆盖浅色 / 深色主题；节点、订阅、域名、设备与连接等隐私信息均已打码处理。

<table>
  <tr>
    <td align="center" width="50%"><img src="docs/screenshots/overview.png" width="320" alt="首页"><br><sub>首页：运行状态、当前节点、实时流量与快捷模式</sub></td>
    <td align="center" width="50%"><img src="docs/screenshots/overview-dark.png" width="320" alt="深色主题"><br><sub>深色主题：完整浅色 / 深色主题适配</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/proxies.png" width="320" alt="节点代理"><br><sub>节点 · 代理：模板策略组、子组展开、节点延迟与收藏</sub></td>
    <td align="center"><img src="docs/screenshots/subscriptions.png" width="320" alt="节点订阅"><br><sub>节点 · 订阅：规则模板、模板故障切换与节点源管理</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/rules.png" width="320" alt="分流规则"><br><sub>分流 · 规则：摘要统计、规则启停与命中测试入口</sub></td>
    <td align="center"><img src="docs/screenshots/device-policy.png" width="320" alt="设备策略"><br><sub>分流 · 设备策略：按 MAC 管理的设备策略卡片与启用状态</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/domain-policy.png" width="320" alt="域名策略"><br><sub>分流 · 域名策略：按域名匹配的策略列表与启用状态</sub></td>
    <td align="center"><img src="docs/screenshots/connections.png" width="320" alt="连接"><br><sub>连接：连接计数、列表 / 拓扑视图切换、筛选与搜索</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/settings.png" width="320" alt="设置运行"><br><sub>设置 · 运行：地址族、运行模式、IPv6 与 UDP/QUIC 选项</sub></td>
    <td align="center"><img src="docs/screenshots/settings-app.png" width="320" alt="设置应用"><br><sub>设置 · 应用：权限、备份配置、导出与恢复</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/settings-diagnostics.png" width="320" alt="设置诊断"><br><sub>设置 · 诊断：日志、内核快照、运行健康与维护</sub></td>
    <td align="center"></td>
  </tr>
</table>

## 功能详解

### 1. 网关与运行模式

- 手机热点 / 局域网透明代理：IPv4 `REDIRECT`、IPv6 `TPROXY`、QUIC 默认拒绝回落 TCP 或可选 TPROXY
- 地址族自动/手动模式、IPv6 拦截、局域网 IPv6 代理、内网直连、UDP/QUIC 代理与全量 UDP 代理（实验）
- 首页快捷切换 `规则 / 全局 / 直连`，实时流量曲线、今日流量、活跃连接与内存占用
- 前台服务常驻通知、开机自启、快捷设置磁贴；内核异常退出自动拉起与退避重试

### 2. 订阅、节点与 Provider

- 订阅添加 / 排序 / 暂停 / 更新 / 删除；自动更新失败采用 `5 分钟 → 15 分钟 → 1 小时 → 3 小时` 退避
- 节点池统一内部别名并附带定义指纹；模板 / 非模板订阅节点均可被普通设备策略组选择
- Provider 级缓存、条件请求、独立刷新周期、单 Provider 刷新、健康检查与缓存统计
- 列表与详情展示本地节点数、Provider 节点数及被设备/域名策略引用数量

### 3. 分流、策略与规则

- **设备策略**：按 MAC、标签表达式、地区、协议、延迟阈值选路，支持回落与 IP 跟随（DHCP 变化自动重建）
- **域名策略**：按域名精确/后缀/关键词匹配，可指定现有策略组或由标签条件选择器选路
- **策略设置**：节点标签、条件模板、延迟调度 / IP 跟随间隔、设备/域名策略备份统一入口
- **枝干快照**：设备/域名策略保存已应用节点快照；节点不可用时定向刷新对应订阅，失败进入冷却
- **自定义规则**：类型/目标选择、拖拽排序、启停、重复规则明细、失效目标提示、规则模板、JSON 导入导出
- **规则命中测试**：支持 `DOMAIN / DOMAIN-SUFFIX / DOMAIN-KEYWORD / IP-CIDR / IP-CIDR6 / SRC-IP-CIDR / MATCH`，展示设备策略 / 域名策略 / 规则副本路径与最终去向

### 4. 节点、连接与设备

- 节点页拆分为「代理 / 订阅」：
  - 代理：当前策略组摘要、策略组切换、节点搜索、延迟排序、隐藏不可用、收藏置顶、单节点/整组测速
  - 订阅：模板切换、故障切换、更新全部、添加订阅、Provider 缓存、节点源开关
- 连接页：列表 / 拓扑表 / 拓扑图、活跃/空闲筛选、搜索、暂停刷新、更多菜单（清理空闲 / 自动清理 / 关闭全部）
- 设备历史与别名、策略来源标注（普通设备 / 设备直连 / 设备策略 / 域名策略 / 未知来源）
- 快捷规则（直连 / 走代理 / 拦截）、设为直连设备 / 取消直连设备、清理空闲连接、关闭全部二次确认

### 5. 健康、诊断与隐私

- 运行健康检查：DNS、端口、代理出口 204、TPROXY、IPv6、域名解析、规则加载与组件级检查
- 健康状态区分「正常 / 未就绪 / 异常」，网络/接口变化即时刷新并保存最近记录
- 诊断页：状态快照、网络链路、配置检查、客户端 IPv6、DNS 查询、内核操作、规则快照、分支快照摘要
- 诊断包 `.zip`：运行报告 + 持久化客户端日志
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

详细使用与排障说明可在应用内「设置 → 应用 → 使用帮助」查看。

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

- 当前包含 **230 项 JVM 测试**（含 Paparazzi 页面级截图：首页卡片与提示卡、设置三分段、策略摘要/卡片、节点代理/订阅分段、连接页、拓扑图、域名策略编辑页、订阅卡片、规则列表浅色 / 深色主题）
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
    overview/    首页（运行状态 + 流量 + 快捷模式 + 待处理事项）
    proxies/     节点页（代理选择 / 订阅管理）
    rules/       规则列表 / 弹窗 / 导入导出 / 命中测试
    policy/      设备策略（列表 / 编辑 / 策略设置 / 标签 / 模板）
    domain/      域名策略与管理
    connections/ 连接列表、拓扑表、拓扑图与连接维护
    subscription/订阅管理 / 详情
    settings/    设置（运行 / 应用 / 诊断三段、弹窗、搜索）
    diagnostics/ 诊断快照与诊断包
    logs/        持久化日志
    components/  通用组件、卡片、提示与设置行
```

## 应用更新与发布

- 更新入口：`设置 → 应用 → 检查应用更新`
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
| [docs/BACKLOG.md](docs/BACKLOG.md) | 待办、信息架构与精致简洁专项记录 |
| [docs/app-update.md](docs/app-update.md) | 应用内更新、签名与 GitHub Release 流程 |
| [docs/adr/](docs/adr/) | 架构决策记录（ADR） |

## 版本记录

当前源码版本：**v2.64.2**（versionCode 272）。历史版本见 [Releases](https://github.com/lcyqss/NODUS/releases)。

| 版本 | 主要内容 |
|---|---|
| v2.64.2 | 修复枝干快照别名映射与缺失定义恢复：旧模板/多订阅快照按稳定节点 key 对齐当前规范别名，定义变化仍冻结旧定义；无法解析的悬空节点自动剔除，解决订阅更新“配置校验失败，已回滚” |
| v2.64.1 | 健康检查历史与「未就绪 / 异常」语义；多订阅节点池与模板订阅架构；设备/域名策略枝干快照、定向刷新与冷却；Provider 级缓存 / 条件请求 / 并发刷新；规则命中测试与重复规则明细；连接策略来源；备份恢复摘要与缺失缓存恢复；诊断包与稳定性修复 |
| v2.64.0 | UI 全面重构与深色主题；首页快捷模式、设置搜索、连接拓扑与设备历史、通知/电池优化引导、内核存活看护、日志与诊断包、更新历史 |
| v2.63.x | TPROXY fwmark 兼容、QUIC/UDP 策略、停止清理、备份恢复修复、应用内更新与发布流水线 |

## 许可证

本项目使用 **GNU General Public License v3.0（GPL-3.0）**，完整文本见 [LICENSE](LICENSE)。

第三方组件：

- [mihomo](https://github.com/MetaCubeX/mihomo) — GPL-3.0
- [meta-rules-dat](https://github.com/MetaCubeX/meta-rules-dat) — 按其仓库声明
