# 下厨房网页

![下厨房网页应用图标、菜谱浏览页和本地收藏夹](docs/banner.png)

基于 Kotlin 和 Android 系统 WebView 的轻量菜谱浏览工具，支持网页浏览、本地收藏、用户脚本和目录备份。

本项目为个人开发维护的非官方开源工具，与下厨房官方无关联。网页内容由原网站提供，相关商标及内容版权归原权利人所有。

## 功能

- 浏览首页、搜索和菜谱详情，支持返回、刷新与加载失败重试。
- 内置可关闭的页面清理脚本，隐藏部分广告和 App 引导，拦截已识别的 App 唤起链接。
- 本地收藏菜谱链接、名称和封面，支持文件夹分组、改名、移动与去重。
- 新建、导入、编辑、排序、启停及导出用户脚本。
- 收藏库和脚本库分别导入、导出为 JSON；支持授权目录自动备份与恢复。

最低支持 **Android 8.0（API 26）**，网页与脚本兼容性取决于系统 WebView 版本。收藏保存的是菜谱入口，查看正文仍需联网；网站登录、验证及其他访问限制由原网站决定。页面清理规则可能随网站改版失效。

收藏及用户脚本保存在本地，应用未接入自建同步服务或统计 SDK。备份文件为明文，请妥善保管。使用第三方脚本前，请确认其来源可信。

## 使用

1. 首次启动选择开始浏览，也可先导入旧数据或选择备份目录。
2. 在菜谱页右上角收藏菜谱，在底部「收藏夹」中管理分组与条目。
3. 通过「更多 → 设置」管理用户脚本、导入导出及自动备份。修改脚本后刷新网页生效。
4. 重装或换机前确认备份成功；重装后重新选择原备份目录，按提示恢复。

备份不包含网页登录状态、Cookie 和封面图片缓存。

## 本地构建

可使用 Android Studio 打开项目，或直接使用仓库中的 Gradle Wrapper。

| 环境 | 版本 |
| --- | --- |
| JDK | 17 |
| Android SDK Platform / Build Tools | 34 / 34.0.0 |
| Gradle / Android Gradle Plugin | 8.9 / 8.5.2 |
| Kotlin / AndroidX WebKit | 1.9.24 / 1.11.0 |

配置 `ANDROID_HOME` 指向 Android SDK，或在根目录创建 `local.properties`（该文件已忽略）：

```properties
sdk.dir=C:/Android/Sdk
```

Windows PowerShell：

```powershell
.\gradlew.bat assembleDebug lintDebug
```

macOS / Linux：

```bash
bash ./gradlew assembleDebug lintDebug
```

首次构建需联网下载 Gradle 与依赖。调试 APK 位于 `app/build/outputs/apk/debug/app-debug.apk`，Lint 报告位于 `app/build/reports/lint-results-debug.html`。连接已开启 USB 调试的设备后安装：

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

本地 `assembleRelease` 生成未签名的 `app/build/outputs/apk/release/app-release-unsigned.apk`。推送 `v1.0.0` 格式的标签后，GitHub Actions 自动构建、签名并发布 APK 和 SHA-256 校验文件。首次发布前请按[发布指南](docs/release.md)配置签名。

## 用户脚本

支持导入 `.js`、`.user.js` 和本项目导出的脚本库 JSON。单个脚本导入后默认关闭，启用前请检查来源、源码和兼容提示。脚本可读取或修改匹配页面的内容，也可能发起网络请求。

| 能力 | 支持范围 |
| --- | --- |
| 页面范围 | `www.xiachufang.com`、`m.xiachufang.com` 的 HTTPS 首页、搜索页、菜谱页和分类页，仅主框架 |
| 匹配规则 | `@match`、`@include`、`@exclude`、`@exclude-match`，只能进一步缩小页面范围 |
| 执行时机 | `document-start`、`document-end`、`document-idle`，取决于 WebView 能力 |
| 样式与存储 | `GM_addStyle`，`GM_getValue`、`GM_setValue`、`GM_deleteValue`、`GM_listValues` 及对应的 `GM.*` 异步存储接口 |

这是有限的脚本兼容层，尚未实现 `@require`、`@resource`、`@connect`、`GM_xmlhttpRequest` 等能力；存在已识别兼容问题的自定义脚本不会执行。内置清理脚本使用独立页面范围，可查看、复制修改或切回内置版本。

## 开发与反馈

项目仅包含一个 `app` 模块，界面使用 Android 原生 View。下列代码目录均相对 `app/src/main/java/com/aken/xiachufang/webview/`。

| 目录 | 用途 |
| --- | --- |
| `ui/` | 原生界面、导航与交互 |
| `webview/`、`sites/` | 网页容器、站点范围与菜谱识别 |
| `bookmarks/`、`backup/` | 收藏、封面缓存、持久化与备份 |
| `userscripts/` | 脚本管理、元数据与注入 |

页面适配和脚本运行时位于 `app/src/main/assets/`；图标与主题位于 `app/src/main/res/`。

提交修改前运行 `assembleDebug lintDebug`；GitHub Actions 会在推送和 Pull Request 时执行相同检查。当前没有自动化单元测试或设备测试，涉及功能的修改还需在设备上验证浏览、收藏、脚本和备份恢复。

问题、建议及权利反馈请通过 GitHub Issues 提交。报告故障时请附应用版本、Android / WebView 版本及复现步骤，日志和截图请先脱敏。

发布前递增 `app/build.gradle` 中的 `versionCode`，更新 `versionName` 并完成设备验证。标签名为 `v` 加上 `versionName`。

## 许可证

[MIT License](LICENSE) 仅适用于本项目原创代码。第三方组件遵循各自许可证。
