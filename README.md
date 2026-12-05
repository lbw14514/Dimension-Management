# Dimension Management

一个把原版和模组维度收进同一套外部配置的 NeoForge 模组，目标是统一管理维度生成、维度规则、内容策略、传送和数据隔离。

> **免责声明**
>
> 这不是 Mojang、NeoForge 或 Waystones 的官方项目，与它们没有隶属关系。
>
> 当前仓库处于 M0 开发阶段，只有开发构建，还没有发布版本。不要把这个项目当成已经发布的模组，也不要在生产存档里直接试。
>
> 任何维度配置、世界生成或玩家状态相关的改动，动手前先备份存档。改 `min_y`、`height`、维度类型、覆盖模组维度这几类操作有明确的数据损坏风险。

**作者** 雾雨卢本伟  
**目标版本** Minecraft 26.1.2 / NeoForge 26.1.2.x / Java 25  
**当前状态** 开发服务器实测通过：自定义维度、`/dm` 命令、逐维度规则和难度、逐维度游戏模式/刷怪/时间/天气、单文件运行时配置、逐维度结构开关、主动清理、未知内容日志、Waystones 兼容加载、安全模式；外部 C++ 规则编辑和玩家交互未用真实客户端验证

| 项目 | 状态 |
|---|---|
| 可行性分析 | 已完成 |
| 设计文档 | 当前 README |
| 设计默认值 | 已确认 2026-12-05 |
| 代码实现 | M1 进行中 |
| 可下载构建 | 本地开发构建可用，未发布 |
| 许可证 | 未定，发布前补 LICENSE |

## 实测记录

2026-12-05 在 NeoForge 26.1.2.130 开发服务器验证：

- 首次启动配置加载正常，生成 1 个自定义维度数据包
- 重启后 `dimensionmanagement:sky_test` 出现在 `/dm list`
- `execute in dimensionmanagement:sky_test` 可以执行
- `/dm list`、`/dm validate`、`/dm build` 正常
- 写入不存在的方块 ID 后正确进入安全模式并跳过数据包生成
- 背包、玩家状态 attachment 注册后服务器正常启动
- `execute in dimensionmanagement:sky_test run gamerule keep_inventory` 返回 true，主世界返回 false
- `execute in dimensionmanagement:sky_test run gamerule spawn_monsters` 返回 false
- `execute in dimensionmanagement:sky_test run difficulty` 返回 Hard
- Waystones 26.1.2.19、Balm、Shogi 加载成功，兼容层注册无异常
- 旧多文件配置首次启动成功导出 `runtime-dimensions.json`，包含服务端环境和 4 个维度
- 手动修改单文件后重启，加载 5 个维度，生成 2 个 managed 维度数据包
- `/dm export` 能刷新服务端环境并保留 dimensions
- `ChunkGeneratorMixin` 应用成功，没有注入错误
- `rules.time=6000` 时 `time query time` 返回 6000
- 全局下雨后 `/dm weather` 显示主世界 raining=true，`sky_test` raining=false
- `spawn_patrols=false`、`spawn_phantoms=false`、`spawn_wandering_traders=true`、`spawn_monsters=false`、`keep_inventory=true` 生效
- 主动清理删除显式拒绝的钻石块，保留未显式拒绝的石头，箱子里的物品进入系统暂存区
- 自动入仓写入 `quarantine/store.nbt` sidecar 和 `audit/quarantine.log` 的 `auto_quarantine` 记录
- 实测自动入仓 1 个钻石块，`/dm quarantine listall` 能查到条目
- 返还/领取/转移事务日志、FTB 发放前取消、ItemEntity 清理、能量/流体日志没有实机验证
- 未知物品写入 WARN 日志并去重
- `/dm compat` 输出 23 条兼容性条目和当前加载状态
- `/dm quarantine menu` 空暂存区输出页头和空提示
- `ServerLevelWeatherMixin` 应用成功
- RCON 控制台中文显示为问号是编码问题，命令执行正常
- CuriosCrashStore 单测覆盖跨维度 sidecar 读写、保留其他维度、缺文件和坏文件回退
- PlayerStateCrashStore 单测覆盖 sidecar 文件写入、跨维度保留、缺文件和坏文件回退；完整 ItemStack 编解码测试需要 FML 环境，未启用
- 内容策略全分类 Mixin 启动成功：RecipeManager、Structure、LootTable、PlacedFeature 都应用
- 战利品实测：允许的战利品表掉落 6 件，被拒的战利品表掉落 0 件
- 配方静态策略单测通过
- `/dm audit`、`/dm safe-mode on/off`、`/dm reload`、`/dm quarantine menu` 在开发服务器执行成功
- QuarantineAuditLog 单测覆盖追加读取、坏行跳过和条数限制
- 暂存区窗口 GUI、`/dm tp`、客户端载荷画面没有实机验证
- 结构、特征、群系入口没有做真实区块/群系回归
- 未做玩家游戏模式、动物生成、模组嵌套容器、宠物/坐骑背包、末影箱和 Curios 的实机验证；箱子顶层物品隔离和主动清理已实测
- 暂存区菜单带条目的返回/领取/销毁点击操作未实机验证
- 未做玩家切维度状态、Waystones 菜单和传送、FTB、Curios 运行验证
- 未做外部 C++ 界面的真实鼠标操作验证

---

# 第一部分 普通使用者

## 这个模组解决什么

原版维度、模组维度、世界生成参数、维度规则、内容限制、传送方式分散在各处。这个模组想把它们收进一套 JSON 配置里，让你用外部编辑器逐维度修改，而不是每次翻模组配置或改数据包。

它适合：

- 整合包作者想统一管理几十个维度
- 服务器管理员想给不同维度设置不同规则
- 想在不卸载模组的前提下限制某些内容出现在某些维度
- 想用 Waystones 做跨维度传送，同时控制哪些方向能走

它不适合：

- 想在一个维度里真正卸载某个模组
- 想让每个维度拥有完全独立的模组环境
- 想不改客户端就隐藏创造物品栏和 JEI 内容

## 能做什么

| 功能 | 说明 | 状态 |
|---|---|---|
| 维度清单 | 列出原版维度、数据包维度和模组维度 | M0 已实现 |
| 外部 JSON 配置 | 单个 `runtime-dimensions.json`，支持外部编辑器 | 已实现 |
| 数据包生成 | 配置编译成世界数据包，重启后加载新维度 | M0 已实现 |
| 逐维度生成器 | noise、flat、debug，指定生物群系源和噪声设置 | 已实现 |
| 逐维度维度类型 | 天空、光照、高度、传送坐标比例、环境属性 | 已实现 |
| 逐维度种子 | 通过 `LevelStem.seedOverride` 或 `neoforge:seed_override` | 已实现 |
| 逐维度刷怪规则 | 怪物、动物、巡逻、幻翼、流浪商人 | 已实现 |
| 逐维度游戏模式 | 进入时继承、给默认值或强制设置 | 已实现 |
| 逐维度游戏规则 | 配置驱动，Mixin 接管 `ServerLevel#getGameRules` | 已实现，外部 UI 待做 |
| 逐维度难度 | 配置驱动，未配置回退全局 | 已实现，外部 UI 待做 |
| 逐维度时间天气 | 固定时钟、clear/rain/thunder；天气按维度独立 | 已实现，时间跟随维度默认时钟 |
| 逐维度世界预设 | 单文件 `world_preset`，按 LevelStem id 取模板，缺失字段时才用 | 已实现，未实机 |
| 逐维度结构生成开关 | `runtime-dimensions.json` 每项 `structures`，Mixin 拦截结构起点生成 | 已实现 |
| 世界创建逐维度界面 | 外部 C++ 界面读写单文件，可新建维度 | 已实现，真实操作未验证 |
| 内容策略 | 模组级默认加单条目覆盖，单条目优先，全分类入口拦截 | 已实现，去重日志 |
| 违禁物品隔离仓库 | 进入限制维度时暂存，离开后按规则返还，管理员可查看和领取 | M1 已实现，待验证 |
| 暂存区管理界面 | 窗口式 GUI 加聊天菜单，分页查看、返还、领取、销毁 | 已实现，GUI 未实机 |
| 暂存区事务 | 返还/领取/转移写 WAL 和 sidecar，编码失败不覆盖旧存档 | 已实现，自动返还/入仓未覆盖 |
| 仓库分页 | GUI 每页 8 条，可上一页/下一页 | 已实现，GUI 未实机 |
| 管理员跨玩家转移 | `/dm quarantine transfer <id> <player>` | 已实现 |
| 管理员审计日志 | 返还、领取、销毁、转移和自动入仓写世界目录 JSONL，`/dm audit` 查看 | 已实现 |
| 审计日志归档 | 单文件超过 5MB 自动改名归档 | 已实现 |
| FTB Quests 奖励 | `GrantItem` 发放前取消，不再只靠延迟清洗 | 已实现，未实机 |
| ItemEntity 审计 | 掉落物进入审计和主动清理 | 已实现，未实机 |
| 清理能量和流体 | 清理方块前查询能量/流体能力并写日志 | 已实现，能力未暴露则不记录 |
| 完整兼容性清单 | `COMPATIBILITY.md` 加 `/dm compat` 动态加载状态 | 已实现 |
| 内容审计 | 每 20 tick 扫描玩家周围 8 个已加载区块，容器、实体背包和物品处理器都查 | 已实现，嵌套容器递归 |
| 主动清理 | 区块加载时清理显式拒绝的方块和实体，带每 tick 预算 | 已实现，方块实体 NBT 记录 |
| 传送 | Waystones 选择器过滤和服务端拦截已兼容；命令和传送门规划 | M1 部分实现 |
| 数据隔离 | 26.1 原生逐维度区块、实体、POI、SavedData | 原生支持 |
| 玩家状态隔离 | 背包、末影箱、Curios、经验、生命、饥饿、药水效果逐维度隔离；末影箱按维度独立存储并在恢复/打开时过滤 | 已实现 |
| 玩家状态崩溃恢复 | 背包、经验、生命、饥饿、药水、末影箱写世界目录 sidecar，登录优先读 sidecar，1 秒同步 | 已实现，未实机验证 |
| Curios 崩溃恢复 | 每次保存写世界目录 sidecar NBT，登录优先读 sidecar，1 秒同步 | 已实现，未实机验证 |

## 不能做什么

**这不是真正的模组隔离 而是内容策略。**

NeoForge 的注册表是全局的。方块、物品、实体、生物群系、配方、结构在启动时注册一次 世界加载前冻结。没有“每个维度一套注册表” 也没有“每个世界重新加载模组”。

本模组不删除注册表内容 只控制某个维度里什么能出现 什么能被使用。采用“入口拦截 + 维度切换检查 + 隔离仓库 + 审计 + 清理”的最终一致性方案。已知违禁内容在主路径拦截 漏掉的由审计和清理兜底。

明确不做：

- 从注册表里删除某个模组的内容
- 按维度隐藏创造模式物品栏、JEI、REI、EMI
- 阻止客户端自定义按键打开模组界面
- 在一个进程里给每个维度装载不同模组
- 保证所有入口绝对拦截
- 隔离模组内部的全局网络、任务数据和静态状态

需要注意：

- 未勾选的模组代码仍然全局加载 只是它的内容在限制维度里被拦截
- 已经生成但无法解析的内容默认保留并记录 不自动删除
- 科技网络只有在维度内存在相关方块、物品或跨维度连接时才可能形成 所以入口检查和跨维度检查很重要
- 真要做到“每个维度不同模组” 只能拆成多个服务器实例 再挂 Velocity 或 BungeeCord 做跨服传送 那不是单个模组能解决的问题

## 内容控制兜底机制

白名单默认拒绝 模组级规则决定一个模组整体是否出现 单条目规则可以覆盖模组级规则。单条目优先级更高 同一个条目同时命中允许和拒绝时拒绝优先。

控制分五层：

1. 入口拦截：放置、使用、合成、掉落、交易、任务奖励、拾取、容器转移、漏斗和管道、自动合成、发射器、物品展示框、盔甲架。
2. 维度切换检查：检查背包、快捷栏、副手、盔甲栏、末影箱、饰品栏、嵌套容器、宠物和坐骑背包。
3. 隔离仓库：违禁物品暂存到独立仓库 不删除。仓库按玩家、来源维度、进入时间记录 不属于任何维度。
4. 定期审计：事件触发加定期分批审计 检查容器、方块实体、实体背包、掉落物等可能绕过入口的位置 每 tick 有预算 超出延后。
5. 主动清理：区块加载时清理违规方块和实体 作为兜底 不替代生成阶段过滤。清理前尽可能记录方块数据、能量和流体 无法安全提取时记录警告。

隔离仓库规则：

- 仓库数据永久保存 直到管理员销毁或按规则返还
- 玩家离开限制维度后 按目标维度的规则自动返还
- 目标维度也不允许时 继续暂存 不强制返还
- 管理员可以查看、转移、返还、销毁 所有操作留日志
- 限制维度内不能从仓库取回被禁物品
- 背包满时有溢出策略 不能把物品丢在地上
- 死亡、退出、崩溃、传送失败都要保证仓库不复制不丢失

未知内容策略：

- 配置里写错的注册表 ID 在加载时报错 不静默忽略
- 运行时遇到无法解析的物品或命名空间 默认拒绝并记录
- 无法判断归属的原始 NBT 和位置要保留 不删除
- 已知但未授权的物品走隔离仓库
- 审计发现的问题写入报告 管理员可以按报告处理

这套机制的目标是“最终一致” 不是“每个入口都绝对拦截”。验收时至少保证：已知违禁内容不能直接使用或放置；进入限制维度后携带的违禁内容被冻结；漏掉的入口能在区块加载或审计中被发现。

## 安装

当前没有发布文件，下面写的是发布后的预期流程。

1. 安装 Minecraft 26.1.2 和 NeoForge 26.1.2.x。
2. 把模组 jar 放进 `mods/`。
3. 可选安装 Waystones 26.1.2.9 或更高版本。
4. 首次启动生成 `config/dimension-management/`。
5. 关闭服务器，编辑维度配置。
6. 启动服务器，用 `/dm validate` 检查配置。
7. 新建世界或按提示重启。

不要在不备份的情况下直接改已有世界的维度高度或维度类型。

## 新建世界

当前流程是单文件：

1. 先把服务器启动一次，让 mod 生成 `config/dimension-management/runtime-dimensions.json`。
2. 把文件拿到外部 C++ 界面里打开，逐维度改开关、生成器、维度类型、种子和规则。
3. 把文件放回服务端同一个位置。
4. 重启服务器，mod 读取单文件并生成数据包。

需要提前知道的边界：

- 单文件取代原来的 `dimensions/**/*.json` 和 `worldgen.json`，旧文件只在第一次启动时用来迁移。
- `server` 段是服务端环境，重启时 mod 会刷新它，UI 改的 `dimensions` 会保留。
- 结构开关只拦新结构起点，已经生成的结构不会删除。
- 每次重启都会按单文件重写已生成维度，改高度、类型或生成器会影响旧世界，必须先备份。
- 游戏模式本质是玩家状态，逐维度做“进入时应用”或“首次进入给默认值”。

## 配置文件

只有一个文件：

```text
config/dimension-management/runtime-dimensions.json
```

首次启动时，mod 会读取旧的 `dimensions/**/*.json`、`_defaults.json` 和 `worldgen.json`，导出这个文件。之后只读单文件，旧文件不再生效。

结构：

```json
{
  "schema_version": 2,
  "generated_by": "dimensionmanagement",
  "generated_at": "2026-12-05T00:00:00Z",
  "server": {
    "minecraft_version": "26.1.2",
    "neoforge_version": "26.1.2.130",
    "mods": [ { "id": "minecraft", "name": "Minecraft", "version": "26.1.2" } ],
    "dimension_types": [ "minecraft:overworld" ],
    "noise_settings": [ "minecraft:overworld" ],
    "biome_presets": [ "minecraft:overworld" ],
    "world_presets": [ "minecraft:normal" ],
    "existing_dimensions": [
      { "id": "minecraft:overworld", "dimension_type": "minecraft:overworld", "loaded": true }
    ]
  },
  "defaults": {
    "content": { "default": "deny", "unknown": "deny_and_log" }
  },
  "dimensions": [
    {
      "id": "dimensionmanagement:sky_realm",
      "enabled": true,
      "source": "managed",
      "override": false,
      "structures": false,
      "dimension_type": { "mode": "existing", "id": "minecraft:overworld" },
      "generator": {
        "type": "minecraft:noise",
        "settings": "minecraft:overworld",
        "biome_source": { "type": "minecraft:multi_noise", "preset": "minecraft:overworld" }
      },
      "seed": null,
      "rules": {},
      "content": { "default": "deny" },
      "isolation": {},
      "travel": {}
    },
    {
      "id": "minecraft:overworld",
      "source": "existing",
      "structures": true
    }
  ]
}
```

字段：

- `server` 由 mod 在每次启动时刷新，UI 只读。
- `server.dimension_types`、`noise_settings`、`biome_presets`、`world_presets` 给 UI 下拉选择用。
- `defaults.content` 给 UI 新建维度时复制。
- `source=managed` 时 mod 生成 `dimension` 数据包；`source=existing` 时只挂规则、内容和结构开关，不生成维度。
- `structures` 控制该维度是否生成新结构。
- `world_preset` 可选；只在 `dimension_type` 或 `generator` 缺失时使用。优先按维度 ID 在预设里找同名 `LevelStem`，找不到才用预设的主世界模板；显式字段始终优先。
- `seed` 是字符串或 `null`。

想直接套预设模板时，省略 `dimension_type` 和 `generator`：

```json
{
  "id": "dimensionmanagement:preset_realm",
  "source": "managed",
  "world_preset": "minecraft:normal"
}
```

- `dimension_type` 支持 `mode=existing` + `id`、`mode=preset` + `preset`、`mode=raw` + `raw`。
- `generator` 直接使用原版 `ChunkGenerator` JSON。
- `content` 空对象按 `deny` 处理；`existing` 维度不写 `content` 时默认允许，避免锁死原版维度。

### 规则、时间、天气和清理

`rules` 支持这些字段：

- `difficulty`：`peaceful`、`easy`、`normal`、`hard`；不写回退全局。
- `gamerules`：游戏规则对象，键用 `server.gamerules` 里的 ID；未写规则回退全局。
- `game_mode`：`survival`、`creative`、`adventure`、`spectator`；登录和切维度时应用。
- `spawn`：`monsters`、`animals`、`patrols`、`phantoms`、`wandering_trader` 布尔值；`monsters` 同时写 `spawn_monsters` 规则，`patrols`/`phantoms`/`wandering_trader` 写对应 26.1 规则，`animals` 用生成事件拦截。
- `time`：0-24000 的整数。按维度类型的默认时钟设置，共享同一个时钟的维度会共享时间。
- `weather`：`clear`、`rain`、`thunder`；通过 `ServerLevelWeatherMixin` 给该维度独立的 `WeatherData`。
- `cleanup`：`remove`、`keep`、`off`。默认 `remove`，只清内容策略里显式拒绝的方块和实体；`keep` 保留方块但入口仍然拦截交互；`off` 不主动清理。

`server.gamerules` 由 mod 启动时导出，列出当前版本可用的规则 ID 和 `bool`/`int` 类型，外部 UI 用它做下拉。

### 逐维度结构生成

每个维度自己的 `structures` 决定是否生成新结构。只挡新结构起点，不删除已经生成的结构。关闭后 `/locate structure` 找不到新结构是正常现象。

### 旧配置迁移

- 旧 `dimensions/**/*.json` 和 `worldgen.json` 只在第一次生成单文件时读取。
- 迁移完成后旧文件可以手动删除，mod 不再读它们。
- `/dm export` 刷新 `server` 段并保留 `dimensions`。
## 命令

命令名还没定，先按 `/dm` 设计：

| 命令 | 作用 |
|---|---|
| `/dm list` | 列出所有维度和实际生效的生成器 |
| `/dm validate` | 只校验配置，不应用 |
| `/dm build` | 把启用维度编译成世界数据包，重启后生效 |
| `/dm reload` | 重载策略和规则，不重载世界生成 |
| `/dm dump` | 输出解析后的配置和生成的数据包 |
| `/dm export` | 刷新单文件里的服务端环境，保留 dimensions |
| `/dm weather` | 输出每个已加载维度的 rain/thunder 状态 |
| `/dm compat` | 输出兼容性清单和模组加载状态 |
| `/dm audit [limit]` | 输出管理员操作审计日志，默认 20 条 |
| `/dm tp <player> <dimension> [x y z]` | 管理员传送玩家到指定维度 |
| `/dm quarantine gui` | 打开窗口式暂存区管理界面 |
| `/dm quarantine menu [page]` | 聊天点击菜单，分页查看和操作暂存条目 |
| `/dm quarantine list` | 查看自己的暂存条目 |
| `/dm quarantine listall` | 查看所有暂存条目 |
| `/dm quarantine return <id>` | 返还给原玩家，要求在线 |
| `/dm quarantine claim <id>` | 把条目领取给自己，管理员用 |
| `/dm quarantine transfer <id> <player>` | 把暂存条目转给另一个在线玩家 |
| `/dm quarantine destroy <id>` | 销毁暂存条目，写审计日志 |
| `/dm safe-mode [on|off]` | 查看、开启或关闭安全模式；安全模式下内容默认拒绝，规则/结构/时间天气/游戏模式暂停 |

当前已实现 `/dm list`、`/dm validate`、`/dm build`、`/dm dump`、`/dm export`、`/dm weather`、`/dm compat`、`/dm audit`、`/dm reload`、`/dm tp`、`/dm safe-mode` 和 `/dm quarantine gui|menu|list|listall|return|claim|transfer|destroy`。

改世界生成、维度类型、种子后，通常需要重启或新建世界。不要指望 `/dm reload` 原地换地形。

## Waystones

兼容 Waystones 26.1.2.19 或更高版本，不接管它的传送实现。

兼容方式：

- `BuildWaystoneSelectionMenuEvent` 过滤目标列表
- `WaystoneTeleportEvent.Before` 做服务端硬校验，不能只靠界面
- 传送后的背包、经验、生命和药水状态由现有维度事件切换
- 支持 `allow_incoming`、`allow_outgoing` 和逐维度 `waystones` 开关
- `travel` 未配置的维度默认允许

Waystones 不在时，模组不加载兼容类；命令传送和传送门策略仍在规划。

## 数据隔离

26.1 已经把每个维度的区块、实体、POI 和部分数据放到：

```text
<world>/dimensions/<namespace>/<path>/
```

每个维度有自己的 `data/`。`level.getDataStorage()` 是逐维度的，`server.getDataStorage()` 是服务器共享的。

这意味着：

- 区块、实体、POI：天然隔离
- 模组自定义逐维度 SavedData：可以隔离
- 计分板、游戏规则、天气、部分时钟数据：仍然服务器级
- 玩家状态：背包、末影箱、Curios、经验、生命、饥饿和药水效果逐维度隔离
- 进度、统计、计分板：全局共享
- 隔离仓库：独立数据 不属于任何维度

新世界默认启用玩家状态隔离。旧世界首次启用前必须备份并做迁移测试。死亡、退出、崩溃、传送失败都要纳入状态恢复测试。饰品栏和末影箱需要按能力或模组接口适配 不能只遍历原版槽位。

末影箱按玩家加维度单独存一份。首次装模组时把当前维度的原末影箱保留为该维度内容；之后进入没有记录的新维度时末影箱默认为空，不复制其他维度的内容。

## 安全建议

- 改维度高度、维度类型、覆盖模组维度前先备份。
- 新配置先在测试世界跑一遍。
- 不要在服务器高峰期重载大量维度配置。
- 覆盖模组维度默认关闭，开启后记录 lockfile 和哈希。
- 新世界默认启用玩家状态隔离，旧世界首次启用前必须备份并做迁移测试。
- 主动清理和审计先在小范围测试，确认每 tick 预算。

## 常见问题

**能在某个维度禁用 Create 吗**

可以按整个模组或单个条目禁用。模组代码仍然全局加载，只是 Create 的内容在限制维度里被入口拦截、隔离和审计。不能把 Create 从游戏里卸载，也不负责隐藏创造物品栏和 JEI。

**被禁物品会被直接删除吗**

不会。默认进入隔离仓库，离开限制维度后按目标维度规则返还。管理员可以查看、转移、返还或销毁，所有操作留日志。

**会坏存档吗**

当前没有 worldgen profile 冻结。修改 JSON 后重启会重写已生成维度，旧世界的高度、类型和生成器可能跟着变。改配置或覆盖模组维度前必须备份。

**支持 Fabric 吗**

不支持。目标只有 NeoForge 26.1.2.x。

**支持 26.2 或 26.3 吗**

先锁 26.1.2。跨小版本 API 会变，不能混用。

**必须装 Waystones 吗**

不必须。装了才能用 Waystones 的传送点和过滤功能。

**能热加维度吗**

静态维度建议重启或新建世界。运行时动态维度计划用 Infiniverse，但客户端命令补全可能需要重连。

## 路线图

| 阶段 | 内容 | 状态 |
|---|---|---|
| M0 技术验证 | 项目骨架、配置读取、维度清单、`/dm` 命令、数据包生成、构建和测试 | 进行中，传送和服务器加载验证未做 |
| M1 Alpha | 逐维度生成器、种子、刷怪、游戏模式、内容策略、隔离仓库、审计、清理、世界生成过滤 | 规则、时间、天气、清理、嵌套容器已做 |
| M2 Beta | 玩家状态首版、逐维度难度和游戏规则分支、模组维度覆盖、外部配置界面 | 单文件配置和外部 C++ 界面已做，规则编辑待做 |
| 后续 | 运行时增删维度、客户端兼容、更多模组适配 | 未开始 |

---

# 第二部分 开发者

## 技术路线

| 模块 | 方案 |
|---|---|
| 维度注册 | 标准数据包 `dimension_type`、`dimension`、`world_preset` |
| 运行时维度 | Infiniverse 26.1.0.1，MIT，`InfiniverseAPI` |
| 外部界面 | `ui` 分支的 Win32 C++ 编辑器，读写 `runtime-dimensions.json` |
| 内容策略 | 白名单加单条目覆盖，NeoForge 事件加必要 mixin，不碰注册表删除 |
| 隔离仓库 | 服务器级独立 `SavedData`，按玩家、来源维度和时间记录 |
| 内容审计 | 事件触发加定期分批，区块节调色板跳过，每 tick 预算 |
| 主动清理 | 区块加载队列，先记录方块数据、能量和流体，提取库存，再删方块和实体 |
| 存档隔离 | 26.1 原生逐维度目录，`level.getDataStorage()` |
| 玩家状态 | 背包、末影箱、Curios、经验、生命、饥饿和药水效果逐维度 |
| 传送 | Waystones 事件兼容；命令和传送门规划 |
| 配置 | Gson + 手写校验 |
| 测试 | JUnit 单元测试 + GitHub Actions CI；GameTest 规划 |

## M0 已落地

- 官方 NeoForge 26.1.2 ModDevGradle 骨架。
- 模组 ID `dimensionmanagement`，主包 `com.wuyulbw.dimensionmanagement`。
- 运行时配置 `config/dimension-management/runtime-dimensions.json`，单文件包含服务端环境、默认值、维度配置和结构开关。
- 首次启动从旧的 `dimensions/**/*.json` 和 `worldgen.json` 迁移，之后只读单文件。
- `ContentPolicy` 已支持模组级允许或拒绝、单条目覆盖、未知命名空间拒绝和 deny 优先。
- `DimensionCatalog` 从 `Registries.LEVEL_STEM` 和 `server.levelKeys()` 生成维度清单。
- `DatapackGenerator` 把启用的 `source=managed` 维度编译成 `<world>/datapacks/dimensionmanagement/`。
- `dimension_type` 支持 `existing`、`preset` 加 `overrides` 递归合并、`raw`。
- 支持 `neoforge:seed_override`。
- 启动时自动生成数据包，`/dm build` 可以手动重建。
- `/dm list`、`/dm validate`、`/dm build`、`/dm dump` 已实现。
- 逐维度结构生成开关：单文件每项 `structures` 加 `ChunkGenerator#createStructures` Mixin。
- 外部 C++ 界面在 `ui` 分支，读写单文件，可以新建和删除维度。
- JUnit 测试覆盖运行时单文件解析、内容策略判定、数据包生成、preset 合并和旧配置迁移。
- 内容策略全分类 Mixin 已接入，战利品、配方、结构、特征、群系入口都有执行点。
- GitHub Actions 构建工作流已添加。

## M1 内容拦截、审计和兼容层已落地

已接入 `ContentInterceptor`，按维度读取内容策略，只处理服务端：

- 方块放置：`BlockEvent.EntityPlaceEvent`
- 方块破坏：`BreakBlockEvent`，取消后通知客户端
- 右键方块和物品：`PlayerInteractEvent.RightClickBlock`、`RightClickItem`
- 实体交互：`PlayerInteractEvent.EntityInteract`、`EntityInteractSpecific`
- 攻击实体：`AttackEntityEvent`
- 生物生成：`FinalizeSpawnEvent`，用 `setSpawnCancelled(true)`
- 生物掉落：`LivingDropsEvent`，过滤被禁物品
- 物品拾取：`ItemEntityPickupEvent.Pre`，物品实体直接转暂存区
- 未配置或禁用的维度默认放行
- 拦截提示走动作栏，带 20 tick 冷却

内容策略全分类执行：

- `recipes`：Mixin `RecipeManager#getRecipeFor` 三个重载，在返回阶段过滤被拒配方
- `structures`：Mixin `Structure#generate`，被拒结构直接返回 `INVALID_START`
- `loot`：Mixin `LootTable#getRandomItems(LootContext)` 和 `getRandomItemsRaw`，被拒战利品返回空
- `features`：Mixin `PlacedFeature#placeWithContext`，被拒特征直接跳过
- `biomes`：特征生成和生物生成时检查位置群系，被拒群系跳过

已接入 `QuarantineStore` 和 `InventorySanitizer`：

- 暂存区挂在 `server.getDataStorage()`，不归属任何维度
- 条目记录玩家、来源维度、时间、原因和物品
- 玩家背包每 20 tick 清洗一次
- 维度切换和登录时立即清洗
- 合成完成和村民交易后立即清洗
- 打开和关闭容器时清洗容器槽位
- 进入允许维度时自动返还，背包放不下就继续保留
- 拾取被禁物品时物品实体直接移除并进入暂存区

已接入后台审计和兼容层：

- `ContentAuditService` 每 20 tick 扫描玩家周围最多 8 个已加载区块
- 审计同时支持 `Container` 和 `Capabilities.Item.BLOCK` 的 `ResourceHandler`
- 审计发现的物品进入系统暂存区，管理员可以 `claim`
- `EnderChestStore` 和 `EnderChestService` 做逐维度末影箱
- `InventoryStateStore` 和 `InventoryIsolationService` 用玩家 attachment 做逐维度背包
- `PlayerVitalsStore` 和 `PlayerVitalsService` 做逐维度经验、生命、饥饿和药水效果
- `CuriosCompat` 和 `CuriosStateStore` 做逐维度 Curios 饰品栏
- `CuriosCrashStore` 每 1 秒写世界目录 sidecar NBT，登录优先读 sidecar 做崩溃恢复
- `PlayerStateCrashStore` 每 1 秒写背包、经验、生命、饥饿、药水、末影箱 sidecar，登录和切维度优先读 sidecar
- `FtbQuestsCompat` 不取消 `ClaimRewardEvent.GrantItem`，发放后下一 tick 清洗并转暂存区
- `WaystonesCompat` 用选择菜单事件过滤目标，用 `WaystoneTeleportEvent.Before` 做服务端拦截
- 暂存区：窗口式 GUI、聊天菜单、`list`、`listall`、`return`、`claim`、`destroy`，操作写审计日志
- `/dm audit`、`/dm reload`、`/dm tp`、`/dm safe-mode` 和 `/dm compat` 已注册

尚未覆盖：

- 审计只处理已加载区块，离线和未加载区块不保证
- 系统暂存条目不会自动返还，需要管理员 `claim`
- Curios 和 FTB 没有装对应模组时不会加载兼容类，也没做运行验证
- 宠物/坐骑远处背包和模组容器深层内容不保证
- 玩家状态 sidecar 没有做真实玩家崩溃、强杀和传送失败测试

已知坑（正常不容易触发）：

- 背包 attachment 只保存原版 41 槽，不含 Curios、末影箱和容器；Curios 有独立 sidecar，末影箱和 vitals 在玩家状态 sidecar 里，容器和模组网络不覆盖。
- 原版潜影盒/收纳袋递归扫描；模组容器通过物品能力清直接拒绝的条目，模组容器里再套模组容器不保证。
- 骑乘实体必扫，其他拥有实体扫玩家 16 格内；远处依赖审计和区块清理。
- 末影箱按维度独立存储，登录、切维度和打开菜单时过滤；关闭菜单时背包清洗也会再扫一遍。
- 配置只支持精确 ID 和 `namespace:*`，`*` 与 `#tag` 不匹配。
- 注册表存在性校验覆盖 blocks/items/entities/biomes/structures/features，recipes/loot 走资源目录；动态生成的内容不保证。
- `recipes` 在服务端查询阶段过滤，客户端配方书可能仍显示被拒配方。
- `structures` 和 `features` 只阻止新生成，不删除已经生成的内容。
- `biomes` 只影响特征生成和生物生成，不改变地形生成，也不阻止玩家进入该群系。
- `time` 跟着维度类型的默认时钟走，共享同一个时钟的维度会共享时间。
- 天气切换有 `rainLevel` 渐变，不是瞬间完全消失。
- 主动清理只清内容策略里显式拒绝的方块和实体；未知内容仍然拦截交互和进暂存，但不清方块。
- 主动清理默认 `remove`；区块加载时清理已存在内容，新放置或新加入的显式拒绝方块和实体会被拦截。
- 数据包在服务器启动事件里生成，新维度要重启才生效。
- `/gamerule` 命令仍写全局规则，逐维度规则只读配置。
- 客户端难度显示仍可能是全局值。
- 玩家切维度状态切换没有用真实客户端验证。
- Curios 崩溃恢复最多回滚约 1 秒；sidecar 在 `<world>/dimension-management/curios/<uuid>.nbt`，未用 Curios 实机验证。
- 玩家状态 sidecar 在 `<world>/dimension-management/player-state/<uuid>.nbt`，最多回滚约 1 秒；未做真实玩家崩溃实测。
- 身外容器（AE2、Refined Storage、Mekanism 网络）不在玩家状态 sidecar 里，仍靠内容策略和审计。
- 单文件里的 `server` 段每次启动都会被 mod 刷新，UI 对 `server` 的改动不会保留。
- 单文件损坏时进安全模式，不覆盖原文件；需要手动修或删除后重新迁移。
- 结构开关只拦 `ChunkGenerator#createStructures`，不删除已有结构，也不拦模组绕过原版结构入口直接写的结构。
- 外部 C++ 界面只保证编译、单测和启动，未做真实鼠标操作验证。
- `world_preset` 只在 `dimension_type`/`generator` 缺失时使用；找不到同名 LevelStem 会回退到预设主世界模板，显式字段优先。
- `/dm tp` 是管理员命令，会绕过 Waystones 的 travel 方向限制。
- 安全模式是 fail-closed：内容默认拒绝，规则、结构、时间天气、游戏模式暂停；不是“只关策略放行交互”。
- `/dm reload` 会重新校验内容 ID 和重载规则，但不重建世界生成数据包。
- 暂存区窗口 GUI 每页 8 条；GUI 和点击操作未实机验证。
- 暂存区审计日志在 `<world>/dimension-management/audit/quarantine.log`，每条同步写，超过 5MB 归档；只记录物品 ID 和数量，不记录完整组件 NBT。
- 暂存区返还/领取/转移和自动返还有 WAL 和 sidecar；自动入仓仍不是完整事务。
- 原始 NBT 保留是保守策略：编码失败时不覆盖旧 sidecar，不静默删除；受物品 codec 限制，不能保证恢复所有未知组件。
- FTB Quests 现在是发放前取消；没有装 FTB 做实机验证。
- 掉落物审计和主动清理已接 ItemEntity；没有实机验证。
- 暂存区 GUI 已分页，但真实客户端点击和跨玩家转移还没实机验证。
- 审计日志 5MB 归档；归档文件不会自动出现在 `/dm audit` 当前页。
- 清理只阻止显式拒绝的方块放置和实体加入；未知内容仍只记录。

## 产品边界

- 外部 C++ 编辑器：不是游戏内 Create World 页面，编辑的是单文件服务端配置。
- 运行时维度创建：改单文件后重启生效，新维度需要启动两次，不是热创建。
- 世界预设：单个维度选 `world_preset`，按同名 LevelStem 取模板，找不到用主世界模板，显式字段优先。
- 安全模式：fail-closed，内容默认拒绝，规则/结构/时间天气/游戏模式暂停。
- `/dm tp`：管理员命令，直接传送，会绕过 Waystones 的 travel 方向限制。
- 客户端配方展示：服务端过滤配方查询，客户端配方书可能仍显示被拒配方。
- 群系规则：只影响特征生成和生物生成，不改变地形，也不阻止玩家进入群系。
- 深度兼容：Create、AE2、Refined Storage、Mekanism、Pipez、Lootr、墓碑、灵魂绑定和其他传送模组目前是能力接口加审计兜底，不是模组级深度适配；网络级存储需要对应模组 API。

仍未完成：

- 内容拦截、审计、玩家切维度状态、末影箱、Curios、FTB 和 Waystones 传送的游戏内验证。
- 外部 C++ 界面的规则/难度编辑和真实交互验证。
- 玩家游戏模式、动物生成、模组嵌套容器、宠物/坐骑背包的实机验证。

## 26.1.2 关键变化

- 数据包格式 101.1。
- 世界存储改为 `dimensions/<namespace>/<path>`。
- `DimensionType` 使用 `attributes`、`skybox`、`cardinal_light`、`has_fixed_time`、`timelines`、`default_clock`。
- 旧字段 `ultrawarm`、`natural`、`effects`、`fixed_time` 不要再用。
- `ResourceLocation` 改名为 `Identifier`。
- `LevelStem` 增加 `seedOverride`，NeoForge 增加 `neoforge:seed_override`。
- 非主世界 `ServerLevel` 使用 `DerivedLevelData` 转发部分世界数据；逐维度难度、时间、游戏模式由本模组服务处理。
- 游戏规则默认是服务器级，逐维度规则由 `ServerLevelMixin` 接管。
- 时间和天气在 26.1 走时钟/timeline；本模组用默认时钟和 `ServerLevelWeatherMixin` 做逐维度控制。
- 26.1 起不少游戏规则 ID 改成 snake_case，配置里不要写旧名字。

## 计划的项目结构

```text
src/main/java/.../dimensionmanagement/
  DimensionManagement.java
  config/
    ConfigPaths.java
    ConfigService.java
    ContentPolicy.java
    ContentPolicyJson.java
    DimensionConfig.java
    DimensionConfigLoader.java
    RuntimeProfileLoader.java
    RuntimeProfileWriter.java
    ServerEnvironment.java
  datapack/
    DatapackGenerator.java
    DatapackService.java
  catalog/
    DimensionCatalog.java
    DimensionSummary.java
  content/
    ContentPolicyService.java
    ContentInterceptor.java
    InventorySanitizer.java
    NestedItemSanitizer.java
  runtime/
    InfiniverseAdapter.java
    RuntimeProfileService.java
  rules/
    DimensionModeService.java
    DimensionRulesService.java
    SpawnPolicyService.java
    TimeWeatherService.java
  teleport/
    WaystonesCompat.java
  policy/
    SpawnPolicy.java
    WorldgenPolicy.java
  quarantine/
    QuarantineActions.java
    QuarantineStore.java
  audit/
    ActiveCleanupService.java
    ContentAuditService.java
    QuarantineAuditLog.java
  network/
    QuarantineActionPayload.java
    QuarantineDataPayload.java
    QuarantineNetwork.java
  client/
    ClientPayloadHandler.java
    DimensionManagementClient.java
    QuarantineScreen.java
  player/
    EnderChestStore.java
    EnderChestService.java
    CuriosStateStore.java
    CuriosCrashStore.java
    CuriosCompat.java
    PlayerStateCrashStore.java
    PlayerStateCrashService.java
  compat/
    CompatibilityCatalog.java
    FtbQuestsCompat.java
  command/
    DmCommand.java
  mixin/
    ChunkGeneratorMixin.java
    LevelAccessorMixin.java
    LootTableMixin.java
    PlacedFeatureMixin.java
    RecipeManagerMixin.java
    ServerLevelMixin.java
    ServerLevelWeatherMixin.java
    StructureMixin.java
src/main/resources/
  dimensionmanagement.mixins.json
  data/dimensionmanagement/...
  assets/dimensionmanagement/lang/...
```

## 构建和测试

Gradle 在本机要避免守护进程占用管道。默认 Java 17 或 21 会失败，需要把 `JAVA_HOME` 指向 JDK 25。

```powershell
$env:JAVA_HOME='C:\Program Files\graalvm-jdk-25.0.3+9.1'
$env:PATH="$env:JAVA_HOME\bin;$env:PATH"
```

测试：

```powershell
.\gradlew.bat test --console=plain --no-daemon *> test.log
Get-Content -LiteralPath test.log -Tail 80
.\gradlew.bat --stop
```

构建：

```powershell
.\gradlew.bat build --console=plain --no-daemon *> build.log
Get-Content -LiteralPath build.log -Tail 80
.\gradlew.bat --stop
```

GitHub Actions 在 `.github/workflows/build.yml` 里用 Temurin 25 跑 `./gradlew build`。

跑服务器：

```powershell
.\gradlew.bat runServer --console=plain --no-daemon *> runserver.log
Get-Content -LiteralPath runserver.log -Tail 80
.\gradlew.bat --stop
```

跑客户端：

```powershell
.\gradlew.bat runClient --console=plain --no-daemon *> runclient.log
Get-Content -LiteralPath runclient.log -Tail 80
.\gradlew.bat --stop
```

构建日志和运行日志只用于本地排查，不要提交进仓库。

## 依赖

| 依赖 | 用途 | 说明 |
|---|---|---|
| NeoForge 26.1.2.x | 模组加载器 | 固定小版本，不跨版本混用 |
| Infiniverse 26.1.0.1 | 运行时维度 | MIT，要求 NeoForge 26.1.0.17-beta 以上 |
| Waystones 26.1.2.19 | 传送兼容 | 可选，`compileOnly`，不打包 |
| Curios 15.0.0+26.1.2 | 饰品栏兼容 | 可选，`compileOnly`，未安装时不加载兼容类 |
| FTB Quests 26.1.2.9 | 任务奖励兼容 | 可选，`compileOnly`，未安装时不加载兼容类 |
| Gson | JSON 配置 | Minecraft 自带 |
| Mixin | 拦截原版逻辑 | NeoForge 自带 |
| GameTest | 自动化测试 | 进 CI |

## 兼容性风险

完整清单见 `COMPATIBILITY.md`，服务器内用 `/dm compat` 查看加载状态。

| 类型 | 风险 | 策略 |
|---|---|---|
| 世界生成大改 | 生物群系修改器和结构全局注册，逐维度过滤可能生成异常 | 自定义维度生成过滤后的 JSON；原版和模组维度用 mixin；逐结构测试 |
| 科技和物流 | 全局网络、全局 SavedData、跨维度传输 | 不承诺隔离；做兼容列表；必要时禁止跨维度物品 |
| 维度传送模组 | 硬编码传送门和维度假设 | 默认不覆盖；单独适配；回归 Boss 和进度 |
| 任务和奖励模组 | 全局任务界面、奖励发放、团队数据 | 奖励入口做适配；漏掉的靠审计；任务 UI 不在范围 |
| 跨维度存储 | AE2、Refined Storage、EnderStorage 等 | 限制维度外仍可能访问内容；禁止相关方块和物品或列入兼容清单 |
| 自定义容器和饰品 | 背包、饰品、工具带、宠物背包 | 能力或 API 适配加审计；不能只遍历原版槽位 |
| 玩家状态模组 | 饰品、背包、墓碑、灵魂绑定 | 背包、末影箱、Curios、生命、饥饿、药水已做；墓碑和灵魂绑定未适配；需要真实崩溃测试 |
| 无法通用适配 | 自定义注册表、全局静态状态、异步网络 | 单独兼容清单；提供开关和 safe mode；不承诺通用修复 |
| 地图和小地图 | 客户端行为，服务端改不了 | 文档说明；可选客户端兼容 |
| 性能模组 | Mixin 冲突 | 客户端和服务端都测；提供 safe mode |
| 权限和经济 | 传送和状态切换被事件顺序影响 | 测权限节点和事件顺序 |
| 旧版本模组 | 1.21.11 及以前不能直接跑 | 只支持 26.1.2 构建 |

## 开发约定

- 一个提交一个主题，不跨包，不超过 10 个文件。
- 注释只写为什么，用中文短句。
- 不提交记忆文件、临时脚本、日志、截图、缓存、构建产物。
- 新依赖写清用途，版本 pin 死。
- 借用代码保留原署名，自己新增的统一署雾雨卢本伟。
- 改 native、构建或 mixin 要写清影响范围和回退路径。
- 测试简短，一条用例只验一件事。
- 状态恢复测试覆盖死亡、退出、崩溃、传送失败和 `keepInventory`。
- 审计和清理必须有每 tick 预算，并做 TPS 回归。
- 无法通用适配的模组单独列入兼容性清单，不承诺通用修复。
- 进 CI 跑不过不许合。

## 参考

- [Minecraft 26.1 官方更新日志](https://www.minecraft.net/en-us/article/minecraft-java-edition-26-1)
- [NeoForge 1.21.11 -> 26.1 迁移说明](https://docs.neoforged.net/primer/docs/26.1/)
- [NeoForge 26.1.2 Javadoc：LevelStem](https://lexxie.dev/neoforge/26.1/net/minecraft/world/level/dimension/LevelStem.html)
- [NeoForge 26.1.2 Javadoc：WorldDimensions](https://lexxie.dev/neoforge/26.1/net/minecraft/world/level/levelgen/WorldDimensions.html)
- [Minecraft Wiki：Dimension type](https://minecraft.wiki/w/Dimension_type)
- [Minecraft Wiki：Environment attribute](https://minecraft.wiki/w/Environment_attribute)
- [Infiniverse GitHub](https://github.com/Commoble/infiniverse)
- [Waystones 26.1 开发者 API](https://mods.twelveiterations.com/minecraft/waystones/26.1/guides/api)
- [Waystones 26.1 warp rules](https://mods.twelveiterations.com/minecraft/waystones/26.1/guides/warp-rules)

---

当前 README 是设计稿加开发进度，不是发布说明。后续要补安装截图、实际配置字段、命令权限、已知兼容列表和许可证。
