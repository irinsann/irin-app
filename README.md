# Irin · 个人工作台

一个面向个人使用的轻量工作台，把日常记录、财务、订阅、媒体、专注计时、笔记、文件管理和倒数日整合到同一个 Web 应用中。原项目：[app.irin.im](https://app.irin.im)（私人站点，不开放访客登录）。

## Android 客户端

[下载最新正式版](https://github.com/irinsann/irin-app/releases/latest) · [构建说明](android-native/README.md)

最低支持 Android 14（API 34）。每个版本提供两种内核、三种架构，共 6 个 APK。

常用手机选择 `arm64-v8a`，老旧 32 位设备选择 `armeabi-v7a`，模拟器 / x86 平板 / ChromeOS 选择 `x86_64`。系统 WebView 版本正常的设备推荐 `webview`（体积小），低版本 WebView 或渲染异常设备推荐 `geckoview`（自带独立内核）。

下载后可用同一版本的 `SHA256SUMS.txt` 核对文件。应用内更新会匹配当前安装的内核和架构。

## 功能

| 模块 | 路由 | 能力 |
| --- | --- | --- |
| 日迹 | `/diary` | 日记、标签、图片、地点记录、全文与 AI 语义检索、周期回顾 |
| 记账本 | `/ledger` | 账户、收支流水、分类、分期、储值卡、自然语言和账单图片 AI 解析、备份 |
| 订阅管理 | `/subscriptions` | 会员订阅、续费、到期计算、多币种 |
| 图床 | `/pics` | 原始图片和视频上传、标签、媒体管理、PicGo 等客户端 API |
| 番茄钟 | `/pomodoro` | 专注/休息计时、历史、复盘与习惯统计 |
| 记事本 | `/notes` | Markdown、自动保存、搜索、历史版本、图片与文件导出 |
| 云盘 | `/drive` | 目录、文件、分片上传、回收站、可撤销的限时/密码分享 |
| 倒数日 | `/countdown` | 重要日期、剩余/已过天数、每年重复、置顶、编辑与筛选、带照片的评论 |

统一宋体界面，支持响应式布局、悬浮移动导航、明暗主题、PWA 安装和部分页面离线使用。应用以单一用户访问为设计前提，不是多租户服务。

## 局域网互传

首页「互传」或应用切换菜单进入 `/localsend`。发布前在工作台 D1 执行 `migrations/0007_pair.sql`，一同部署 `src` 和 `public`。配对接口沿用 Access 登录保护。

- 网页直连需要两个设备登录相同账号，使用同一局域网。每个账号的新配对码会替代旧码，2 分钟有效。D1 暂存 WebRTC 会话描述，连接建立时删除，遗留记录由定时任务清理。文件通过有序数据通道传递，不经过 R2 或服务器中转。网络隔离或浏览器限制可能阻止连接。
- 每批最多 100 个文件、128 MiB。接收方确认后在浏览器内存中接收，点击文件保存，离开页面前请保存。两端均可发起下一批。
- 原版 LocalSend 支持通过系统分享面板转交文件，或输入客户端提供的局域网 IPv4 分享地址，在客户端托管的页面上传或下载。需对应客户端版本支持。网页没有原生 UDP 发现能力。
- 使用 Node 24 运行 `node --test tests/*.mjs`。安装 playwright-core 并设置 CHROME 为浏览器执行文件路径后，可运行 `node tests/localsend-smoke.cjs` 测试双向传输。

## 技术结构

- ES Modules + 原生 HTML、CSS、JavaScript；无需前端框架。
- Cloudflare Workers 统一入口，Workers Static Assets 承载前端。
- 一个 D1 保存八个模块的结构化数据；一个私有 R2 桶按前缀管理媒体、文件和备份。
- Workers AI 用于记账解析和日记回顾；Vectorize 保存日记语义检索向量。
- Cloudflare Access 负责管理端登录保护，Worker 内部验证 Access JWT；图床上传使用独立 API Token。
- 三个独立主机名逻辑隔离：私有工作台、公开媒体资源、公开云盘分享。不得把私有 R2 桶设为公开桶。
- 三个 Cron Trigger 执行周期性回顾、备份和清理。

## 仓库内容

```
src/                         Worker 入口及八个模块的服务端代码
public/                      页面、样式、脚本、字体、图标和 PWA
db/schema.sql                全新空 D1 数据库的初始化结构
docs/historical-migrations/  历史增量迁移，仅供参考
docs/worker-metadata.example.json  Worker 绑定和变量的脱敏示例
docs/DEPLOYMENT.md           自建部署指南及安全注意事项
scripts/configure-domains.py  首次配置自有域名
```

这份公开源码不包含原站点的数据库记录、R2 文件、向量、Access 凭据、API Token、账号邮箱或生产资源 ID。源代码中的实际域名被换成不可解析的示例地址；部署时需要配置自己的域名和 Cloudflare 资源。

## 自行部署

从 [部署指南](docs/DEPLOYMENT.md) 开始。请使用自己 Cloudflare 帐户中的新资源，不要连接原站数据库。空库结构已进行 SQLite 完整性测试；全新 Cloudflare 账号的端到端部署及 AI 模型可用性需自己验证。

## 许可证

本项目原创代码采用 [MIT + NO CLAUDE License（MITNC-1.0）](LICENSE)，允许其他适用主体按许可条件使用、修改、分发及商业使用，并对 Anthropic, PBC 及许可证定义的排除方作出限制。该许可证是 source-available（公开源代码）许可，并非 OSI 批准的开源许可证。

第三方字体依各自的 SIL Open Font License 1.1（见 `public/subscriptions/fonts/`）；运行时加载的 Noto Serif SC 也依其原许可证。第三方内容不因本仓库许可证而重新授权。
