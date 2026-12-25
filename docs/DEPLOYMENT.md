# 自建部署指南

此项目来自 Cloudflare Workers 生产站的脱敏源码快照。当前示例使用 Cloudflare 的资源绑定方式；部署前需要在你自己的账户中创建资源和配置 Access。不要使用原作者或他人的 Cloudflare 资源标识。本文是配置检查清单，不是全自动部署器。

## 1. 域名

在自己的 Cloudflare Zone 下准备三个不同的 HTTPS 主机名，例如 `app.example.com`、`assets.example.com`、`share.example.com`。从仓库根目录运行：

```bash
python3 scripts/configure-domains.py app.example.com assets.example.com share.example.com
```

换成你的实际域名。只有需要迁移旧链接时才配置 `--legacy-media` 或 `--legacy-share`。脚本同时更新前后端的主机名判断和 Worker 配置模板的 CDN URL；请审查改动。

## 2. 创建资源

- 一个新的 D1 数据库：绑定名称 `DB`，对空库执行 `db/schema.sql`。该文件不包含私人记录。历史 migrations 不要再次运行。
- 一个新的私有 R2 桶：绑定 `STORAGE`。应用自动管理 `pics/`、`diary/`、`ledger/` 等前缀以及云盘对象。不要开启 R2 公共访问。
- Workers AI：绑定 `AI`。模型由文本配置控制，模型可用性与定价可能变动。
- 新的 Vectorize 索引：绑定 `VEC`，BGE-M3 向量维度为 1024，距离度量使用 cosine；保持 embedding 模型和索引维度一致。
- Workers Static Assets：将 `public/` 作为静态资源目录，绑定 `ASSETS`。设置 Worker 优先处理请求（run_worker_first=true），HTML 模式 none；所有私有模块应先经过认证，不可将文件作为独立公开 Pages 站点。

D1 可通过 Cloudflare 控制台或官方 [D1 CLI](https://developers.cloudflare.com/cf/) 执行一次初始化 SQL；应先验证目标确实是新建的空库。不要导入生产备份。

## 3. Worker 配置

入口 `src/index.js`，兼容日期 `2026-12-23`，兼容 flags 包括 `nodejs_compat`。开发者可把源码通过 Cloudflare API 上传为 ES module，并保留相对导入路径；或按官方 [Cloudflare CLI](https://developers.cloudflare.com/cf/projects/) 配置构建流程，把同一组资源绑定声明到项目配置。具体部署方式需根据 CLI 版本和项目环境验证。

[worker-metadata.example.json](worker-metadata.example.json) 是 Cloudflare Workers script API metadata 的脱敏示例。将整个 `src/` 下的 JavaScript 模块上传（`src/` 对应 Worker 模块根目录，`index.js` 为主模块）；静态资源按 [Workers Static Assets](https://developers.cloudflare.com/workers/static-assets/) 的上传流程提交及绑定。模板中的资源 ID、桶名、索引名和身份属性均必须换为自己的。不要把填完的配置提交回公开仓库。

### 必须配置认证

在 Cloudflare Zero Trust 创建覆盖私有工作台域名的 Self-hosted Access 应用，允许自己的邮箱，不允许所有用户。关闭 Worker 的公开 workers.dev 及不受保护的预览 URL。公开资源和分享主机名不应对管理端路由提供访问。

- `ACCESS_TEAM_DOMAIN`、`D_ACCESS_TEAM_DOMAIN`、`L_ACCESS_TEAM_DOMAIN`、`S_ACCESS_TEAM_DOMAIN`：自己的 `<team>.cloudflareaccess.com`，不带路径。
- `P_ACCESS_TEAM_DOMAIN`：同一团队域名，带 `https://`。
- `ACCESS_AUD`：Access 应用 audience（AUD）。
- `OWNER_EMAIL`：唯一允许的用户邮箱。
- `PICS_API_TOKEN`：使用密码学随机 Token，在 Worker Secrets 中单独配置，绝不能放入源码、普通 vars、README 或提交历史。

保留所有 Access 验证；不要使用开发环境绕过认证的开关来部署生产。

### 其他配置

模板中已列出默认文本模型、图片模型、备用模型、Embedding 模型、备份保留数量、时区偏移以及共享图床 CDN 配置。可按你的使用情况修改。

绑定三个自有 Custom Domains 到同一个 Worker。配置以下 UTC Cron（与现有代码分支一致）：

| 时间表达式 | 任务 |
| --- | --- |
| `0 15 * * SUN` | 日记每周回顾 |
| `0 16 1 * *` | 日记每月回顾 |
| `0 20 * * *` | 记账备份和云盘维护 |

## 4. 上线检查

使用空库和无隐私测试数据验证，不要在真实账户测试破坏性请求。

- 未登录的工作台以及管理 API 返回 Access 登录或 401。
- 登录后八个模块均可打开；测试新增、删除与查询。
- 图床公开 CDN 只返回明确公开的媒体；无 Token 的上传失败。
- 云盘公开分享只可访问分享目标，测试失效、撤销、密码、回收站和分片上传。
- PWA manifest、Service Worker、移动端与桌面端布局正常。
- 检查 Workers AI 和 Vectorize 模型/索引，以及定时任务和日志。
- 记账或日迹上传的共享图床媒体以公开链接提供，勿将敏感附件上传至公开媒体路径。

不要自动部署或把测试资源绑定到生产。当前仓库没有 CI 自动部署，避免修改源码时意外覆盖线上环境。
