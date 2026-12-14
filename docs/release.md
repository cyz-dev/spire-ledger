# 发布前检查（发布者）

这个文件给打包和发版的人看。版本号和发布由维护者决定（AGENTS.md 第 2 节第 8 条）。

## 前提

发布包不带任何图片，也不下载。卡图、遗物图和遭遇图都在运行时用玩家本机的游戏资源绘制；遭遇图的做法见 [architecture.md](architecture.md) 的 `EncounterArt` 一段和 [issues/2026-11-01-monster-images.md](issues/2026-11-01-monster-images.md)。

## 发版前逐项确认

| 检查 | 怎么确认 | 不通过会怎样 |
|---|---|---|
| jar 里没有图片、没有 `monster-images/` 目录 | `build.ps1` 打完包会自动检查，命中就失败 | 构建失败；不要绕过这段检查，也不要手动 `jar cf` |
| 离线断言与统计导出探针通过 | `build.ps1 -Check`；`integration-stats-options.ps1` 在中文 1024×768 和 1920×1080 下各跑一次，结果里 `encounter_art_drawn` 应接近全部 | 统计或遭遇图回归 |
| 图片不进仓库 | `src/`、`viewer/`、`samples/` 里不提交 png | 污染仓库，资源目录整体复制进 `$classes` 时会被闸门拦下 |
| `ModTheSpire.json` 和 `Recorder.VERSION` 一致 | 发版提交单独一笔，两处同时改 | 记录里写的版本与 Mod 版本不符 |

## 发布

维护者说“发布”时 GitHub Release 和创意工坊都发。

1. 打 tag `vX.Y.Z`，`gh release create` 上传 `SpireLedger.jar` 和 `SHA256SUMS.txt`。
2. 创意工坊条目 [3856270487](https://steamcommunity.com/sharedfiles/filedetails/?id=3856270487)（公开，2026-12-14 由 1.0.0 创建）。Steam 客户端需已登录。在 `build/workshop/` 放 `config.json`（`steamPublishedID` 填 `3856270487`，`changeNote` 写本版说明，`visibility` 为 `public`）和 `content/SpireLedger.jar`，不放 `image.jpg` 就保留现有预览图。在游戏目录运行 `jre\bin\java.exe -Djava.awt.headless=true -Dfile.encoding=UTF-8 -jar mod-uploader.jar upload -w <build\workshop 的完整路径>`，再用 `GetPublishedFileDetails` 回读标题、公开状态和文件大小。
