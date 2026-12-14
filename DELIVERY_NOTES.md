# X 媒体保存（Android）v1.4

保存 X / Twitter 推文里的视频与图片原图。v1.4 新增**登录会话**，让已登录账号本人有权查看的内容也能进入同一套最高画质择优与下载流程。

## 先讲清楚「登录 / 隐私才能下载」的边界

这次实现的是**你自己的账号、你自己有权查看的内容**，方式是本机 WebView 自助登录 + 观察页面自己收到的响应，等同于在浏览器 DevTools 里看 Network 面板。

| 场景 | 支持 | 说明 |
| --- | --- | --- |
| 需要登录才可见的推文 | ✅ | 登录会话打开该推文，页面自己会拿到媒体数据 |
| 受保护（protected）账号、且你是已授权粉丝 | ✅ | 你的会话本来就能看，App 只读取该会话收到的数据 |
| 敏感标记 / 年龄门槛内容 | ✅（你账号有权限时） | 同上，不做任何标记绕过 |
| 登录态才暴露的更高画质档 | ✅ | 与公开结果合并，继续走 v1.3 的 MP4+HLS 择优 |
| 未关注 / 无授权的他人私密推文 | ❌ | 不绕过关注关系、权限校验或访问控制 |
| 付费墙 / 订阅专属 | ❌ | 不规避付费或授权机制 |
| 加密流（SAMPLE-AES）/ DRM | ❌ | 明确报错跳过，不规避技术保护措施 |

**一句话**：App 不帮你越过任何一道权限门，只是让你在自己已经打开的门里，把内容按最高画质存下来。

## 本轮更新（v1.4）

1. **「登录会话」按钮**（标题栏，登录后显示 ✓）
   - 新增 `LoginActivity`：平台内置 WebView 打开 `https://x.com/i/flow/login`，**由你自己在官方页面输入账号密码**
   - App **不接触密码**、不读取输入框内容、不上传任何凭证；cookie 只留在系统 `CookieManager`
   - 支持「打开 X 登录页 / 打开并抓取 / 退出登录 / 返回解析」，退出会清除本机会话 cookie 与缓存
2. **会话响应抓取**
   - 在同一已登录会话里打开推文 `https://x.com/i/status/<id>`
   - 注入只读 JS hook，**仅把页面自身 `fetch` / `XHR` 收到的 GraphQL 响应文本回传本机 Java**，不改写任何请求或响应
   - 递归从 `extended_entities.media[]` 提取 `video_info.variants` 与图片，结构与 queryId/features 解耦
   - 校验响应必须包含目标推文 ID、且缓存归属于同一推文，避免把推荐流/别的推文混进来
3. **与公开结果合并择优**：登录会话贡献的媒体与公开端点结果去重合并，来源显示 `… + 登录会话`，继续使用 v1.3 的候选列表、最高画质规则、进度条与分目录保存
4. **同源 cookie 边界**：下载请求只对 `x.com` / `twitter.com` / `twimg.com` 的**精确域或其子域**附加本机会话 cookie；第三方服务与无关域名一律不带

> 验证时发现并修掉一个真实风险：用 `endsWith("twitter.com")` 会把 `api.fxtwitter.com` 误判为同源，导致会话 cookie 被发到第三方域。已改为精确域匹配（含子域）并加断言覆盖。

## 使用（登录场景）

1. 主界面点 **「登录会话」** → 点「打开 X 登录页」→ 在页面里自行登录
2. 顶部输入要查看的推文链接（主界面已填的会自动带过来），点 **「打开并抓取」**
3. 页面加载出视频/图片后，状态区显示 `已捕获页面响应 #N（xx KB）`；必要时上下滑一下或点开视频
4. 点 **「返回解析」** → 主界面显示「已登录（本机会话）」→ 点「解析链接」
5. 日志里 `来源：… + 登录会话`，按「登录会话贡献 N 个媒体 / 与公开结果合并，新增 N 项」核对，然后照常勾选下载

## 本轮交付物

- **XVideoSaver.apk** — 已签名可安装应用（73 KB，versionCode 5 / 1.4）
- **XVideoSaver.zip** — 完整 Android Studio 工程源码（纯 Java、零第三方 SDK）
- **README.md** — 本说明

> **覆盖安装**：沿用同一自签名证书（`xvideosaver.p12`），1.0～1.3 可直接覆盖，无需卸载。

## APK 参数与校验

| 项 | 值 |
| --- | --- |
| 包名 | `com.example.xvideosaver` |
| 版本 | 1.4 (versionCode 5) |
| minSdk / targetSdk | 26 / 34 |
| 签名方案 | APK Signature Scheme v2 + v3（官方 apksig 生成并回读验证通过） |
| 权限 | `INTERNET`；`WRITE_EXTERNAL_STORAGE`（仅 Android 9 及以下） |
| 第三方 SDK / 后台服务 / 服务器上传 | 无 |

- APK **SHA-256**：`a05870957afd8b0615ff4d35e514c7646e02bb4579c4d8f0b40789cd0c52c6f7`
- 签名证书 **SHA-1**：`4C:56:9F:CF:91:E0:92:62:A7:E4:48:03:E3:76:C5:4C:B9:F3:2D:6C`
- 证书 SHA-256：`1D:E1:C3:7D:84:FA:82:F8:1A:4B:98:56:E6:98:53:D2:CB:86:4F:8A:9E:56:E0:02:03:3B:9A:E1:D6:68:1B:A9`
- 密钥库：`xvideosaver.p12`（首版已交付），PKCS12，别名 / 存储密码 / 密钥密码均为 `xvideosaver`

## 不变的能力

- v1.3：MP4 直链 + HLS master 最高档统一择优、HLS 分片下载（fMP4→mp4 / TS→ts）、AES-128 解密、直链模式
- v1.2：跟随系统深浅色 + 白字、更新日志按钮、`下载/推特视频/` 与 `下载/推特图片/`、图片 `name=orig` 原图
- v1.1：字节进度条、清空按钮、多视频/图片统一勾选
- **零重编码**：写入的是 CDN 原始字节；TS 输出附 `ffmpeg -i in.ts -c copy out.mp4` 提示
- **合规**：仅用于保存你自己拥有版权或已获授权的内容。「能看见」不等于「可随意再分发」，请遵守 X 服务条款与所在地著作权法律

## 验证记录（v1.4）

- 官方 ApkVerifier 在 API 26–34 回读：`verified=true`，v2 与 v3 均通过，签名者 1 个，无错误 / 无警告
- ZIP 完整（`unzip -t` 5 个条目全 OK）；`resources.arsc` 未压缩且 4 字节对齐
- 二进制 Manifest 含 2 个 activity；`aapt2 dump badging` 显示 1.4 / versionCode 5、minSdk 26 / targetSdk 34、权限、启动 Activity 正确
- `classes.dex` 为 DEX 038、41 个类，含 `LoginActivity`（含 `Bridge` 内部类）与 `LoginSession`
- 字符串池确认 `x.com/i/flow/login`、`x.com/i/status/`、`__XVBridge` hook JS、`extended_entities`、`auth_token=` / `ct0=`、`isXHost`、v1.4 日志全文均在包内
- **登录会话解析单独跑过 13 项断言，全部 PASS**：仿 TweetDetail 多层嵌套响应递归提取到 3 档 MP4 + 1 个 HLS master + 2 张图、选最高 1280×720、图片升级 orig、会话缓存归属与 ID 校验、cookie 同源精确匹配（含 `api.fxtwitter.com` 拒绝用例）
- 之前版本的 HLS 9 项断言仍通过

**未做**：真机安装与联网实测。沙盒没有 Android 设备/模拟器，也没有可登录的真实 X 账号，因此 WebView 登录流程、X 页面 hook 时机、真机 MediaStore 中文目录写入与深浅色观感**尚未在手机上验证**。请装好后按上面 5 步试一条你有权查看的推文；若「已捕获页面响应」一直为 0，通常是 X 页面结构或 WebView UA 变更导致，日志与状态区会给出线索。

> 已知实现取舍：不支持 `EXT-X-BYTERANGE`、多 `EXT-X-KEY` 轮换、独立 AUDIO group；WebView 抓取依赖 X 页面自身发出 GraphQL 请求，若平台改用其他加载方式需更新 hook 规则。这些都不影响「不越权」的边界。

## 源码与重新构建

`XVideoSaver.zip` 是标准 Android Studio 工程，纯 Java、零第三方依赖。

**Android Studio（推荐）**：2023.1+（JDK 17）+ SDK Platform 34 / Build-Tools 34 → `File → Open` 解压目录 → Gradle Sync → `Build → Build Bundle(s)/APK(s) → Build APK(s)`。

**命令行**：JDK 17 + Android SDK + Gradle 8.2 → `gradle wrapper && ./gradlew assembleDebug`。

> 本 APK 由手工工具链构建：aapt2 → ECJ → D8 → apksig。链接阶段使用带 `package` 属性的临时 Manifest；源码工程保持 AGP 8 标准的 `namespace` 写法。用 `xvideosaver.p12` 配置 `signingConfig` 即可用同一证书发布。

## 故障排查

| 现象 | 处理 |
| --- | --- |
| 一直显示未登录 | 在 WebView 里完成登录后再点「打开并抓取」；状态区以 `auth_token` / `ct0` 判定 |
| 「已捕获页面响应」为 0 | 上下滑页面或点开视频触发加载；必要时重新点「打开并抓取」 |
| 提示缓存属于另一条推文 | 在登录页重新抓取当前这条推文再返回 |
| 登录后仍拿不到媒体 | 该账号对这条推文无查看权限，或平台改了响应结构；不提供绕过手段 |
| 下载 403 | 同源 cookie 只对 x.com / twimg.com 附加，CDN 直链过期时重新解析一次 |
| 输出 `.ts` 打不开 | VLC/MX 播放器，或 `ffmpeg -i in.ts -c copy out.mp4` 转封装（不重编码） |
| 找不到文件夹 | 文件管理器搜「推特视频」/「推特图片」 |
| 安装被拒 | 核对证书指纹；Android 8.0 以下不支持 |
