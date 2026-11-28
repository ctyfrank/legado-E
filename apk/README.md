# 安装包

本目录存放已构建好的安装包，方便直接下载安装。

| 文件 | 应用名 | 包名 | 版本 | 大小 |
|---|---|---|---|---|
| `本地阅读1-共存版.apk` | 本地阅读1 | `io.legado.app.local` | 3.26.112821 (17267) | 15.33 MB |

## 说明

- **共存版**：包名 `io.legado.app.local`，与官方 Legado / 阅读Sigma（`io.legado.app`）以及其它构建版本**互不冲突**，可同时安装。
- 已用调试证书签名（SHA-256 `b98e0480c33b15bf4d0906a67040b948221125fcd7a8530cee2b28fcbf699d96`），可直接安装；因为不是正式证书，不能上架应用商店。
- APK SHA-256：`0ffa6989b411b0c95036d10a43b428c9cd10c470f9eefce40ae2daf5a6dd7b01`

## 自己构建

```bash
# 共存版（io.legado.app.local，应用名「本地阅读1」）
./gradlew :app:assembleAppCoexist

# 普通 debug 包
./gradlew :app:assembleDebug
```

产物路径：`app/build/outputs/apk/app/coexist/`

## 该版本的能力范围

纯本地阅读器：TXT / EPUB / UMD / MOBI 阅读、替换净化、目录规则、书签、朗读（TTS）、备份/WebDAV、Web 服务（电脑浏览器访问）。
已移除：在线书源、订阅源（RSS）、规则引擎（JS）、搜索、发现、换源、字典、音视频、漫画、统计等。
详见根目录 [README](../README.md) 与 [docs/slim-analysis.md](../docs/slim-analysis.md)。