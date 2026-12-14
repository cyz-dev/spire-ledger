# Spire Ledger（尖塔账本）

《杀戮尖塔 1》的本地记录与复盘 Mod。打开账本就能看当前局或当前存档位的最近一局，悬停楼层查看选择和资源变化，也可以查看个人统计与标准化率、导出统计长图，或重打已保存的回合。数据保存在本机，不上传。

当前发布版：**[v1.0.0](https://github.com/cyz-dev/spire-ledger/releases/tag/v1.0.0)**（正式版，2026-12-14）。各版本的改动见 [docs/changelog.md](docs/changelog.md)。

## 安装与升级

1. 在 [Steam 创意工坊](https://steamcommunity.com/sharedfiles/filedetails/?id=3856270487) 订阅，或从 [Releases](https://github.com/cyz-dev/spire-ledger/releases) 下载 `SpireLedger.jar`。
2. 退出游戏和 ModTheSpire，把文件放到游戏目录的 `mods/`，替换旧版同名文件。已有账本记录会保留。
3. 在 ModTheSpire 勾选 BaseMod、StSLib 和 Spire Ledger，再启动游戏。
4. 在 Mod 设置中确认“本地尖塔账本记录”（English: `Local Spire Ledger recording`）已开启。需要重打时，再开启“回合快照记录（练习/重打）”（English: `Turn checkpoint recording (practice/replay)`），进入新战斗生成快照。

基础环境：游戏 `12-18-2022`、ModTheSpire `3.30.3`、BaseMod `5.56.0`、StSLib `2.12.0`。

不要同时启用旧版 STS1 State Notes 或单独的 SaveStateMod。账本已内嵌所需组件，重复加载会导致启动失败。

## 怎么用

从主菜单的“尖塔账本”或局内顶栏图标打开。顶部可以直接切换“最近一局”“历史对局”“个人统计”，关闭账本就回到游戏。

- **看一局**：路线按幕排列。鼠标悬停楼层看详情，点击固定；下方查看遗物和牌组，滚轮翻看卡牌。没有可重打快照时，页面会区分“当时 Mod 组合不支持”“快照在出牌后才观察到”和“本层没有快照附件”。
- **看统计**：选择职业、进阶和日期。放弃局、操作来源、最少样本量等条件放在“更多筛选”中。统计按当前存档位分开。按幕分组的页面（卡牌、Boss 遗物、遭遇平均承伤、药水使用、火堆行动、实际战损）另有“幕”下拉，Boss 遗物只到第 2 幕；实际战损页再用“回复”下拉在全部 / 有回复 / 无回复之间切换，每幕总战损始终保留。总览显示平均终局牌组、平均得分、商店/事件/每局删牌，并附 95% 区间：胜率用 Wilson 区间，均值用 ±1.96 标准误；另有当前连胜和最长连胜，按筛选后的对局序列计算，胜负未知的局跳过、不读职业，仅胜/仅败筛选下显示“—”。
- **导出统计**：进入“个人统计 → 导出”，先选内容：卡牌抓率、火堆行动、涅奥选项、Boss 遗物或实际战损。卡牌、火堆、Boss 遗物和实际战损再选幕（卡牌、火堆、实际战损为第 1–4 幕，Boss 遗物为第 1–2 幕；选“全部”时导出该内容的每一幕）；卡牌可选“一般率 / 标准率”，涅奥和 Boss 遗物可选“一般率 / 标准率 / 胜率”，火堆可选“行动次数 / 标准化倍”，实际战损按幕列出且只导出全部对局（不区分有无回复）。药水使用只在统计页按幕查看，没有导出图。“导出 PNG+CSV”写出当前所选幕的图片、`metrics.csv` 和 `metadata.json`；幕选“全部”时一次写出该内容的每一幕，每幕单独成图（不拼成长图），CSV 合并为一个文件、按幕分成多张表。CSV 只含本次导出的幕与条目，列名、口径与分档均为中文。之后可点“打开文件夹”。图片抬头印出全部筛选条件、数据来源、选中局数与胜率、本图口径和分档说明，最后一行是口径版本和导出时间；选中的账本局含已知自动化操作时标题加“含求解器”。实际战损的遭遇图用你本机游戏的怪物资源实时画出，想换图时把同名图片放进 `~/.spire-ledger/monster-images/`（见下文）。
- **排除无色牌与牌数分档**：卡牌页和导出页可以勾选“排除无色牌”，含无色牌的选牌屏整屏不计，一般率和标准率一起重算。“时间、牌组与金币”页按七档列出终局牌组张数。
- **导出总览与商店**：在“个人统计 → 总览”任一子页点“导出总览”，一次写出总览长图、`metrics.csv` 和 `metadata.json`，包括胜负、五类删牌、牌数分档、逐幕通过率、资源和死因。导出页另有“商店购买与删除”，按幕导出购买和删牌次数。
- **重打回合**：点击战斗楼层，选一个已有快照的回合。当前战斗用“重打此回合”；历史记录用“练习此回合”，会打开独立练习窗口，打完这场后可以回到地图接着往下打。
- **从此层继续**：点击一层，选“从此层继续”，练习窗口从这一层的进入存档开始，地图、遗物、牌组都和当时一样，之后可以一直打下去。每层只保留最新一份存档，S/L 后从另一个节点进入同一层，原来那条路径上的这一层就不再提供这个按钮。

一般率等于被选次数除以出现次数。卡牌分档 T0–T6 按 90%、75%、60%、45%、30%、15% 分界；从未选取和样本不足单独显示。标准率（`standardized-v2`）借用 TinyCat 的 Plackett-Luce 模型：把每个奖励屏看成一次多选一，按“哪些牌同屏、最后选了谁”估出每个选项的份额。“跳过”也是一个选项，歌唱碗算作跳过，所有份额合计 100%。歌唱碗自己的实际选取率列在该幕最后，标“实际占比”。份额说明你在同屏候选之间更偏向谁，不是卡牌强度，也不能和一般率相减；无法拟合的幕显示“—”。

涅奥与 Boss 遗物的“胜率”是选了该选项/遗物的局里赢了多少，属于选后相关，不是该选项带来的收益；每局只计一次，仅胜/仅败筛选下显示“—”。三种口径分开显示，Boss 遗物在三种口径下都按幕分组。胜率暂不在图片里给区间，CSV 的“95%下限 / 95%上限”给出 Wilson 区间作提示。

火堆标准化倍 = 该条目占比 ÷ 随机基线（100 ÷ 平均候选池）。候选池按 TinyCat 口径，把每张可升级牌各算一个选项，加上可用的抽烟/举重/挖掘/回忆，不含睡觉，也不把锻造整体算作一个选项；战锤和咖啡杯会移除对应选项，第三幕为进第四幕而拿的回忆是固定成本，不计入。涅奥与 Boss 遗物的标准率只使用带完整选项记录的局。火堆、涅奥和 Boss 遗物的导出按段做 Fisher-Jenks 分档（`section-tiers-v1`，最多 7 档 S–R00，同值同档），火堆行动次数是计数、不分档；实际战损改用 TinyCat 的危险度分档：Boss 单独为 T0，其余按场均战损降序等人数分 T1–T4（极危、高危、中危、低危），同值同档，样本不足单列，事件战与第四幕不分档；卡图沿用 T0–T6 或 S–R00。

导出图中的“跳过”用空白卡图占位；涅奥使用游戏内选项名称和空白卡图占位；Boss 遗物使用游戏内遗物图片，跳过同样留白。实际战损按幕分节，导出只含全部对局，不区分有无回复；第 1–3 幕 Boss 为 T0，其余遭遇按场均战损降序等人数分 T1–T4，同值同档，样本不足单列，事件战与第四幕不分档。敌人图片用你本机游戏的怪物资源实时画出，与战斗里的待机形象一致；想换图时，把与遭遇同名的 png 放进 `~/.spire-ledger/monster-images/`（例如 `Jaw Worm.png`），它会优先显示。Mod 不带也不下载任何图片。红、蓝奴隶贩子是两场不同遭遇，界面、CSV 和图片分别显示“红奴隶贩子”“蓝奴隶贩子”，统计不合并。

## AI 参考对照（可选）

总览页可以切换到 AI 参考视图，把自己的选择和 Apotheosis 网络在 A20 铁甲下的十万局贪心对局对照。数据来自 [StS-Apotheosis/Greedy5M-001](https://huggingface.co/datasets/StS-Apotheosis/Greedy5M-001)，CC BY 4.0，作者 Kevin Kainan Li。Mod 不含这份数据：用 [`tools/greedy5m`](tools/greedy5m/README.md) 离线生成汇总 `~/.spire-ledger/reference/greedy5m-summary.json` 后，任何存档位的总览页都会出现「查看 AI 样本」按钮。汇总的统计口径版本和当前 Mod 不一致时不会显示，需要重新生成。

生成汇总需要 Python 3.11+ 和 [uv](https://docs.astral.sh/uv/)，首次会下载约 450 MB 数据，转换和汇总在普通电脑上几分钟内完成，步骤见 [tools/greedy5m/README.md](tools/greedy5m/README.md)。AI 视图只覆盖 A20 铁甲，没有连胜和战损；它是一个贪心策略的选择分布，不是最优打法。

## 重打与兼容性

在基础环境上，支持以下可选 Mod 的指定版本：

| Mod | 版本 |
|---|---|
| SuperFastMode | 1.0.8，已测 10 倍速 |
| STS1 Combat Solver | 0.9.6 及以后 |
| Colored Map | 2.4.1 |
| Colored Powertips | 2.3.0 |
| Highlight Path | 0.0.3 |

八个 Mod 同时启用时，已在原生游戏中验证回合录制、当前战斗重打和独立练习。重打会停止求解器自动执行、清空旧结果，恢复后可以手动操作或重新计算。其他 Mod 或版本仍可记录，但不提供回合恢复。

正常记录和浏览不会主动推进游戏随机数。测试中，快照录制、界面导航和 PNG 导出前后的游戏 RNG 状态一致。只有你主动重打时，才会把战斗和随机数恢复到所选快照。求解器 0.9.6 及更早版本的静态扫描可能因为内嵌 SaveState 的恢复代码显示 RNG 警告；0.9.7 起求解器把尖塔账本列为受信任 Mod，不再显示。

旧局没有保存的回合快照和楼层存档，无法补建。独立练习使用隔离环境，不写正式存档，也不计入正式统计。练习窗口沿用你的语言、音量和窗口大小，并带上你当前启用、且版本与白名单一致的已审核 Mod（回合恢复白名单另含 RunHistoryPlus 1.8.3、HideInfo 0.0.1、justclick 0.1.1、lolifontmod 0.2 和 CardImageReplacer 2.0）；求解器不带进练习。

如果另一个 Mod 截获了鼠标点击，账本的下拉点不开，账本顶部会出现红色告警并列出可能相关的 Mod；按 `Ctrl+Shift+R` 生成诊断报告后提 issue。

## 数据与统计范围

记录保存在 `~/.spire-ledger/runs/`，导出图片、`metrics.csv` 与 `metadata.json` 在 `~/.spire-ledger/exports/`。Windows 的 `~` 通常是 `C:\Users\<用户名>`。升级时保留整个 `.spire-ledger` 目录即可。

个人统计读取游戏目录 `runs/` 下的原版 `.run` 和账本记录，按对局关联，避免重复计算。原版 `.run` 先按严格 UTF-8 解码，失败时回退 GBK（中文 Windows 的默认编码与 TinyCat 一致），并去掉 UTF-8 BOM；两种编码的旧局都能读取。逐层复盘页目前只展示账本记录；仅有原版 `.run` 的旧局可参与统计，但没有账本的完整决策详情与回合快照。缺少存档位信息的旧账本记录单独放在“旧记录：存档未知”。

“操作来源未核实”表示无法确认动作来自人还是自动化，不表示幕数或奖励来源丢失。原版 `.run` 没有这项信息；与求解器同装也不等于已识别每个自动化动作。未知来源默认可参与统计，已知自动化选择会排除。

## 1.0 更新

1.0 是 0.5.0 之后的第一个正式版，包含 0.6.0 的四个测试版和之后合入的改动。主要变化：

- **统计**：卡牌抓率计入全部选牌屏（`metrics-v3`）；卡牌、Boss 遗物、遭遇、药水、火堆和实际战损都能按幕查看；新增当前连胜与最长连胜、排除无色牌、牌数分档、商店购买与删牌导出和“导出总览”。同一局同时有账本记录和原版 `.run` 时只算一次，冲突的关联记录不再重复计入。
- **AI 参考对照**：可选的 Greedy5M 汇总，用法见上文。
- **复盘与重打**：每回合录一条快照，读档回到同一场战斗不再拆成两场，同一局面只存一份；新增“从此层继续”，练习窗口沿用你的设置和已审核 Mod。
- **记录**：卡牌奖励屏开着时直接点地图，这一屏记为跳过并补进原版 `.run`；遭遇图用本机游戏资源实时绘制，Mod 不带任何图片。
- **速度**：统计页切换主题、分类和最少样本时不再重新读取全部记录。

感谢 haotiangod 提交的 issue 和 PR（#18、#20、#22、#23、#28、#30、#31、#33、#35、#36、#37）。逐版改动见 [docs/changelog.md](docs/changelog.md)。

## 问题反馈

遇到问题时，按 `Ctrl+Shift+R` 生成诊断报告，文件位于 `~/.spire-ledger/bug-reports/`。提交 issue 时附上版本、Mod 列表、复现步骤和截图；也可以先看[已关闭问题](https://github.com/cyz-dev/spire-ledger/issues?q=is%3Aissue+state%3Aclosed)。

- [手动测试清单](docs/testing.md)
- [产品定义](docs/product.md)
- [结构与路线](docs/architecture.md)
- [统计口径](docs/metrics.md)

## 从源码构建

需要 JDK 8 或支持 --release 8 的较新 JDK（JDK 8 自动用 `-source 8 -target 8`）、本机游戏及上述依赖，还需要 SaveStateMod 1.3.0 的 JAR。脚本不会下载或分发游戏本体。

```powershell
./build.ps1 -Game '<游戏目录>' -SaveStateSource '<SaveStateMod-1.3.0.jar 的完整路径>' -Check
```

输出为 `build/SpireLedger.jar`。脚本打完包会检查 jar 里有没有图片或 `monster-images/` 目录，命中就报错——**发布包不带任何遭遇图**。发版前请过一遍 [docs/release.md](docs/release.md)。

原生游戏测试入口见 `integration-stats-ui.ps1`、`integration-stats-options.ps1` 和 `integration-replay.ps1`；真实对局布局测试依赖维护者本地记录。总览与 Boss 标准率另有独立 Python 校验：

```powershell
. ./tools/paths.ps1
$javaTarget=Get-SpireJava8Target
javac -encoding UTF-8 @javaTarget -cp "build\gson;build\stats-classes" -d build\dump test\StatsDump.java
java -cp "build\gson;build\stats-classes;build\dump" spireledger.stats.StatsDump "<游戏目录>\runs" 0 build\dump-out
python test/check_overview.py --runs "<游戏目录>\runs" --slot 0 --java build/dump-out/overview.tsv --ids build/dump-out/overview-ids.tsv
python test/check_boss_standardized.py --runs "<游戏目录>\runs" --slot 0 --java build/dump-out/boss-shares.tsv
```

仓库不附带游戏本体、SaveStateMod 或构建好的 jar；协作者测试时使用维护者提供的构建，或按上面的命令自行构建。

许可：自有代码 GPL-3.0（见 [LICENSE](LICENSE)）。内嵌的改造 SaveState 来自 boardengineer 的 STSStateSaver，MIT 许可；它和其他第三方组件的说明见 [NOTICE.txt](NOTICE.txt)。
