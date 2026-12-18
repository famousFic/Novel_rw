# NovelReader WebView 套壳版

HTML+JS 做界面，**Java WebView 提供文件读写能力**，兼顾网页版开发效率与原生文件权限。

## 相比纯网页版的差异
| 能力 | 纯网页版 | WebView 版 |
|---|---|---|
| 打开本地 txt | 用户点选 | 点选 **+ 可按路径直读** |
| 保存 | 下载新文件 | **直接覆盖原文件** |
| 列出目录 txt | ❌ | ✅ `listTxt` |
| 存储权限 | 无 | 需授权（代码自动申请） |

## 编译
Android Studio 打开本目录 → Build APK。或命令行：
```bash
chmod +x gradlew && ./gradlew assembleDebug
```
产物：`app/build/outputs/apk/debug/app-debug.apk`

minSdk 21 / targetSdk 33，Android 5.0 ~ 13 可运行。

## JS ↔ Native 接口（`Native` 对象）
- `pickFile()` 调系统文件选择器
- `readFile(path)` → Base64(UTF-8)
- `saveFile(path, b64)` → `OK:路径` / `ERR:原因`
- `listTxt(dir)` → JSON 数组
- `getAppDir()` / `getDownloadsDir()` 可写目录
- `toastMsg(s)` / `openStorageSettings()`

Native → JS：`Native_onFileLoaded(name, b64, path)`

## 权限说明
首次启动会跳「允许管理所有文件」，Android 11+ 不授权则只能写应用专属目录（`getAppDir()`）。
