# 发布 Android APK

## 首次生成签名

在 PowerShell 中用 JDK 17 的 keytool 执行一次。密钥保存在用户目录，已有同名文件时请先确认是否应沿用。

```powershell
$store = Join-Path $HOME 'xiachufang-release.jks'
if (Test-Path -LiteralPath $store) { throw '签名文件已存在' }
keytool -genkeypair -keystore $store -storetype JKS -alias release -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=Xiachufang WebView Developer"
```

输入并确认密钥库密码。提示输入别名的密钥密码时，直接回车可使用相同密码。证书名称会公开，可将 CN 改成自己的开发者昵称。请离线备份 JKS 和密码，以后每个版本沿用同一密钥。

## 配置 GitHub Secrets

仓库 Settings → Secrets and variables → Actions → New repository secret。逐一添加以下四项。

| 名称 | 值 |
| --- | --- |
| `KEYSTORE_BASE64` | 下方命令复制的完整文本 |
| `KEYSTORE_PASSWORD` | 密钥库密码 |
| `KEY_ALIAS` | `release` |
| `KEY_PASSWORD` | 别名的密钥密码，若直接回车则填密钥库密码 |

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("$HOME\xiachufang-release.jks")) | Set-Clipboard
```

Base64 可直接还原私钥，请勿提交或分享。粘贴后清理剪贴板及其历史记录。限制仓库写入权限，建议用标签规则保护 `v*`，只为审查过的提交打标签。发布使用内置 GitHub Token，无需另配个人令牌。

## 发布版本

首次使用当前版本 1.0.0。后续更新时递增 `app/build.gradle` 的 `versionCode` 并更新 `versionName`。提交工作流和代码，推送分支后，在目标提交上执行：

```powershell
git tag v1.0.0
git push origin v1.0.0
```

仅接受 `v主版本.次版本.补丁版本` 数字标签。Actions → Android release 会执行 Release 构建、Lint、版本和对齐检查、签名及验签，然后自动生成发布说明，上传 APK 和校验文件。标签与 APK 版本不符或缺少密钥时会失败。修正 Secrets 后可以重跑失败任务。已发布的版本请使用新版本号和新标签更新。

首次从 Debug 切换到正式签名时，先导出收藏和脚本并确认备份可用，再卸载 Debug、安装正式版并恢复数据。
