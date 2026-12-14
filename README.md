# XD — X 媒体保存（Android）

轻量安卓应用，保存 X / Twitter 推文里的**视频最高画质**与**图片原图**。

纯 Java、零第三方 SDK、无后台服务。只使用公开只读端点或**用户自己登录会话**中页面已收到的响应；不注入凭证、不绕过权限或技术保护措施。

## 功能

- 粘贴推文链接，或从 X App「分享」直接填入；也支持 `mp4` / `m3u8` / 图片直链
- 画质候选池：progressive MP4 各档 + HLS master 最高 `BANDWIDTH`/`RESOLUTION` 变体，按分辨率优先、码率决胜，日志列出全部候选与选中原因
- HLS 分片下载（fMP4 → `.mp4`、TS → `.ts`）、`EXT-X-KEY AES-128` 解密；**全程零重编码**，写入 CDN 原始字节
- 图片 `name=orig` 原图；视频/图片统一勾选列表，默认全选
- 真实字节进度条、清空按钮、更新日志按钮；跟随系统深浅色、白字
- 保存位置：视频 `下载/推特视频/`，图片 `下载/推特图片/`
- 「登录会话」：本机 WebView 自行登录，读取该账号**本人有权查看**的内容（不接触密码、不上传凭证）

## 快速开始

**Android Studio（推荐）**：2023.1+（JDK 17）+ SDK Platform 34 / Build-Tools 34 → `File → Open` 本仓库根目录 → Gradle Sync → `Build → Build Bundle(s)/APK(s) → Build APK(s)`，产物 `app/build/outputs/apk/debug/app-debug.apk`。

**命令行**：JDK 17 + Android SDK + Gradle 8.2 → `gradle wrapper && ./gradlew assembleDebug`。

仓库根目录附已签名的 `XVideoSaver-v1.4.apk`（73 KB，Android 8.0+，可直接安装）。签名密钥 **未入库**，覆盖升级请使用自己保管的 `xvideosaver.p12`。

## 版本

| 版本 | 主要变化 |
| --- | --- |
| 1.4 | 登录会话（本机 WebView，账号本人有权查看的内容） |
| 1.3 | HLS 最高档纳入择优、分片下载、AES-128、直链模式 |
| 1.2 | 跟随系统深浅色 + 白字、更新日志按钮、中文分目录、图片原图 |
| 1.1 | `下载/X/`、字节进度条、清空按钮、多视频勾选 |
| 1.0 | 首个版本：公开推文视频最高画质 MP4 |

完整变更记录见应用内「更新日志」；交付说明与校验值见 [DELIVERY_NOTES.md](DELIVERY_NOTES.md)。

## 边界与合规

- 只处理公开推文，或**登录账号本人有权查看**的内容；不绕过关注关系、付费墙、年龄门槛、访问控制或技术保护措施（SAMPLE-AES / DRM 明确拒绝）
- 「最高画质」上限为平台公开/该会话提供的最高档；X 不对外提供作者上传的原始母版
- 图片「原图」= 平台保存的最大一份
- 仅用于保存你自己拥有版权或已获授权的内容。「能看见」不等于「可随意再分发」，请遵守 X 服务条款与所在地著作权法律

> 本仓库暂未附带开源许可证，默认保留所有权利。若要开放协作，请自行添加 LICENSE。

## 目录

```
app/src/main/java/…      MainActivity / LoginActivity / LoginSession
app/src/main/res/        布局、深浅色配色、字符串
DELIVERY_NOTES.md        交付说明、校验值、验证记录、故障排查
XVideoSaver-v1.4.apk     已签名安装包
```
