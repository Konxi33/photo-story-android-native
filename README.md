# 照片故事 · 安卓原生版

把一组照片写成一册能直接打印的图文册。这是 **Kotlin + Jetpack Compose 原生实现**，不依赖 WebView —— 系统 WebView 坏掉的老机器也能正常打开。

- 应用 ID：`com.konxi.photostory.native`
- 版本：0.2.0.0.m（versionCode 5）
- 最低系统：Android 8.0（API 26），targetSdk 35
- 权限只要 READ_MEDIA_IMAGES / READ_EXTERNAL_STORAGE（安卓 13 以下），没有网络权限也能用

## 为什么有原生版

同系列还有一份 [Capacitor + React 的手机版](https://github.com/Konxi33/photo-story-mobile)。那套靠系统 WebView 渲染，在 OPPO PBAM00（安卓 8.1）这类 WebView 被孤立（`isOrphaned=true`）的机器上会白屏。要让这类机器稳定可用，只有绕开 WebView 一条路：用 View 系统自己画。

两版共用同一套设计语言、同一把签名证书，但**包名故意不同**（原生版是 `com.konxi.photostory.native`）。同包名会让安装原生版时把 Capacitor 版整个替换掉，而原生版读不到 WebView 版的 IndexedDB —— 用户会以为项目全丢了。分装两个包名后两版可以共存，谁都不动谁的数据。注意两边备份格式不互通。

## 目录

```
app/src/main/java/com/konxi/photostory/
  MainActivity.kt        唯一 Activity，Compose 根节点
  AppViewModel.kt        全局状态：项目、照片、任务队列
  data/                  SQLite（Db.kt）、仓库（Repo.kt）、模型、AI 配置、备份
  media/                 图片入库与缩略图（ImageStore.kt）、画面评分（Scorer.kt）、AI 调用（AiClient.kt）
  export/                成书 PDF（BookPdf.kt）
  ui/                    RootScreen（导航 + 底部标签）、Theme、通用控件、浮层
  ui/pages/              首页、相册、照片详情、项目、排版、设置、存储、回收站、AI 设置
app/src/main/res/        图标与主题
```

## 构建

需要 JDK 17+ 与 Android SDK 35。

```bash
# 在项目根目录建 local.properties，指向你的 SDK
echo sdk.dir=/path/to/Android/Sdk > local.properties

./gradlew assembleRelease     # 产物在 app/build/outputs/apk/release/
```

发布版签名读取根目录 `keystore.properties` 与 `.jks`，都不在仓库里；没有它们时 `assembleRelease` 会退回 debug 签名，仅供自测。

## 数据在哪

- 数据库与照片：应用私有目录，卸载即清空
- 设置里有「备份」：导出一个自包含的压缩包，换机可以整包恢复

## 版本

当前 0.2.0.0.m。
