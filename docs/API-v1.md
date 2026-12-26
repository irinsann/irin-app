# Irin API v1 · 原生客户端接入契约

## 起点

版本化入口为站点同源的 `/api/v1`。现有 Web SPA/PWA 和原有模块接口仍兼容，不需要迁移数据。八个模块共享同一个 Worker、D1 和 R2；API 层不创建新的数据资源。

- `GET /api/v1/health`：验证 API 可用性。
- `GET /api/v1/session`：当前授权用户、认证类型和可用模块。
- `GET /api/v1/openapi.json`：OpenAPI 3.1 路由契约，自动从网关注册表生成。
- `/{module}/api/...`：现有兼容入口；新原生客户端应使用 `/api/v1/{module}/...`。

## 身份、安全、缓存

必须通过现有 Cloudflare Access 登录。网关不会新发放 token；Access 边缘可能先返回登录重定向，而不是下方 JSON。原生应用的系统浏览器登录、会话交接、续期、退出与安全存储应当作为后续独立认证设计；不要硬编码站点密钥、图床令牌或 Access 服务令牌。既有同源写入限制仍生效，API 不放宽跨域权限。图床客户端令牌及站外分享接口不在 v1 注册表内。

所有 v1 响应使用 `Cache-Control: private, no-store`，并附 `X-API-Version: 1` 与 `X-Request-ID`。PWA Service Worker 不缓存 API、用户文件、图片或授权信息。勿将账户信息写入分析日志；问题排查使用 request_id。

## 响应

JSON 成功结果统一为：

```json
{"ok":true,"data":{"status":"ok","version":"1"},"meta":{"api_version":"1","request_id":"example-request-id"}}
```

data 保留原模块原始 DTO，包括原有 ok 字段、金额、日期、分页字段和 ID；这样现有业务逻辑无需重复实现。不要假定所有模块的分页或时间字段已经统一。

错误结果：

```json
{"ok":false,"error":{"code":"CONFLICT","message":"资源状态已变化","details":{"conflict":true}},"meta":{"api_version":"1","request_id":"example-request-id"}}
```

使用 HTTP 状态处理成功和失败；客户端应依赖 error.code，不要解析中文提示。409 冲突可能附最新笔记或当前版本；404 表示路径或资源不存在；405 包含 Allow；413 上传过大；429 需要退避；5xx 通用提示，不返回内部异常。GET 失败可以有限退避重试；写入不要自动重试（尚未全局支持幂等键）。取消请求不代表服务器已回滚。

文件下载、预览和导出保留原始响应字节、Content-Type、Content-Disposition、Range/206 等语义，不强制套 JSON；驱动器上传分片保留 PUT 二进制请求体。保留现有模块的 multipart/原始二进制上传方式；具体文件格式、大小限制和请求字段以模块实现为准。

## 模块与资源

| 模块 | v1 路径 | 包含 |
|---|---|---|
| 日迹 | diary | entries、calendar、on-this-day、tags、media、ai |
| 记账本 | ledger | transactions、accounts、prepaid-cards、installments、stats、AI、backups |
| 番茄钟 | pomodoro | settings、sessions、images、stats |
| 倒数日 | countdown | events、comments、comment-images |
| 记事本 | notes | notes、search、tags、images、revisions |
| 云盘 | drive | list、nodes、uploads、parts、shares、stats |
| 图床 | pics | images、upload、tags |
| 订阅管理 | subscriptions | members、records、summary、rate |

所有允许的方法和路径、部分常用查询参数可查 OpenAPI。各模块的数据结构沿用现有代码，此阶段先冻结路由、状态、错误和下载契约；详细的字段级 DTO、分页统一、幂等和原生登录流程留待客户端开发时逐项完善，不应直接把现在的开放式 JSON schema 当作完整强类型 SDK。

## 开发测试

在支持 Web Fetch API 的 Node.js 22+ 环境，以 ES module 模式运行：
`node --experimental-default-type=module tests/api-v1.test.mjs`

该测试不访问生产数据或网络，验证注册表、路由冲突、版本化响应、错误、文件原样传输及令牌接口排除。
