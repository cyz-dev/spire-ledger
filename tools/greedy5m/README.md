# Greedy5M-001 投影转换器

离线工具，不属于 Mod 本体。用 [sts-trace](https://github.com/StS-Apotheosis/sts-trace)（MIT）重放 [Greedy5M-001](https://huggingface.co/datasets/StS-Apotheosis/Greedy5M-001)（CC BY 4.0，Kevin Kainan Li）的整局记录，每局写一行仿原版 `.run` 的 JSON，供 `TraceArchive` 和 `Native.read` 读取。数据集只存动作编号，牌、遗物、事件和怪物只能靠重放得到。

## 运行

```
uv run --project tools/greedy5m tools/greedy5m/convert.py --data <缓存目录> --parts p00-p09 --out <缓存目录>
```

- 缺少的分片会从 Hugging Face 下载 `games.parquet`、`decisions.parquet`、`manifest.json`（不下 `policy.parquet`），并核对 manifest 的局数和决策数。
- 输出 `<out>/projection/pNN.jsonl.gz`（按 game 排序、字节稳定，与进程数无关）、`pNN.report.json`（胜负、杀心、进第四幕、删牌来源计数）和同目录的 `colorless-ids.json`。
- `--jar` 指向游戏的 `desktop-1.0.jar`（默认 Steam 路径）：读事件按钮文字作 `player_choice`，并核对引擎的牌、遗物、药水、事件名等于游戏 ID。
- `--workers`（默认最多 12）和 `--chunk`（默认 250 局）控制内存，每个进程约 0.8 GB。`--limit N` 只转每片前 N 局，用于冒烟。
- 依赖固定在 sts-trace 提交 `219ac2f`，引擎为 Apotheosis v1.2.0 的 `self-sts-engine` 预编译轮子（Windows 和 Linux x86_64）。仓库的 `.gitignore` 不含 `.venv`，用 `UV_PROJECT_ENVIRONMENT` 把虚拟环境放到仓库外。

第二步，先运行 `build.ps1` 编译统计内核，再生成游戏读取的汇总（p00–p09 约 20 秒）：

```
java -cp "build/gson;build/stats-classes" spireledger.stats.TraceReport <projection 目录> <colorless-ids.json> ~/.spire-ledger/reference/greedy5m-summary.json "Greedy5M-001 p00–p09 · CC BY 4.0 Kevin Kainan Li"
```

## 字段来源

| 字段 | 来源 |
|---|---|
| `card_choices` | 卡牌奖励屏，同 sts-trace `guides/02_card_picks.py`：同层同候选的屏只计最后一次选择，跳过为 `SKIP`，唱钵为 `Singing Bowl` |
| `boss_relics` | Boss 遗物屏，不含涅奥换遗物 |
| `campfire_choices` | 火堆访问。`ai_options` 为可用选项，`ai_grid` 为锻造网格（锻造时取实际网格，其他访问按未升级可升牌种推算，两者在 p00 全部一致），`ai_pool` 为网格牌种数加启用的回忆、抽烟、举重和挖掘 |
| `items_purchased`、`items_purged` 及楼层 | 商店决策；删牌看牌组差 |
| `ai_event_removals`、`ai_neow_removals`、`ai_cage_removals` | 相邻出战外决策的 `deck_size` 净减少，按所属事件、涅奥或 Boss 遗物归类；下一步由牌组选择确认补回牌数的减少（转换、潘多拉魔盒）不计；排除吸血鬼和 N'loth |
| `damage_taken` | pr/37 的精简口径，只写两类战斗：已核实死因的最后一战（用于 `killed_by`）和杀心局的心脏战，不写伤害数。遭遇名取引擎遭遇表（事件里的 Boss 战记为 `Mind Bloom Boss Battle`），回合数取最大回合。写心脏战是为了让 `Native.read` 认定杀心 |
| `killed_by` | 仅死亡、最终决策仍在战斗且最后一战与终局同层时填遭遇名；其他死亡 `AI_DEATH`，另有 `AI_STALLED`、`AI_TURN_CAP`、`AI_DECISION_CAP`；其余结局直接报错 |
| `path_per_floor`、`current_hp_per_floor`、`max_hp_per_floor`、`gold_per_floor` | 每层最后一条决策 |
| `event_choices` | 每次事件一条，`player_choice` 为首个非强制按钮的文字；伤害、治疗、最大生命和金币取事件内出战外决策的差 |
| `potion_use_per_floor` | 使用药水的决策 |
| `relics`、`master_deck` | 最后一条出战外决策 |
| `ai_last_deck_size` | 最后一条决策的 `deck_size` |

故意不写 `timestamp`、`chose_seed`、`score`、`playtime`：`TraceReport.Builder` 要求这三类事实未知。

## 已知差异

- 事件 `player_choice` 是引擎按钮文字，不是原版结果字符串。
- 遭遇名是引擎遭遇表对出战首个决策怪物的推断，没有游戏侧的真值。
- `damage_taken` 不含伤害数，AI 战损不可用（metrics.md）。
