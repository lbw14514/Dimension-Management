# Dimension Management 速查表

适用于 `0.1.0-alpha.5`，Minecraft 26.1.2 / NeoForge 26.1.2.130 / Java 25。

## 1. 安装和第一次启动

1. 备份世界。
2. 把 `dimensionmanagement-0.1.0-alpha.5.jar` 放进服务端 `mods/`。
3. 启动一次，生成：
   ```text
   config/dimension-management/runtime-dimensions.json
   ```
4. 改配置或打开 `dmui.exe` 编辑。
5. 重启服务器。

旧版 `dimensions/**/*.json`、`_defaults.json`、`worldgen.json` 会迁移到单文件。迁移前先备份。

## 2. 编辑器怎么用

1. 服务端启动一次，生成运行时配置。
2. 打开 `dmui.exe`。
3. 选择 `runtime-dimensions.json`。
4. 主界面选世界类型（正常/超平坦/放大化等）、维度类型（主世界/末地/模组类型）、游戏模式、结构和种子。
5. `高级选项` 展开来源、维度类型模式、世界预设、生成器和群系。
6. `内容策略` 按模组/物品/方块/实体勾选；列表来自服务端扫描。
7. `规则/难度` 改难度、刷怪、时间、天气、清理、游戏规则。
8. 保存。
9. 服务端 `/dm validate`，再 `/dm reload`；世界生成改动需要 `/dm build` 和重启。

编辑器的 `server` 段是服务端启动时刷新的，不要依赖界面里改这部分。

## 3. 配置文件结构

```json
{
  "schema_version": 2,
  "player_scan": { "exempt_permission_level": 0 },
  "server": {},
  "defaults": {},
  "dimensions": []
}
```

- `player_scan.exempt_permission_level` 写 0 到 4，权限等级达到这个值的管理员跳过玩家物品扫描；0 关闭，安全模式不豁免。
- 豁免只作用于背包、饰品、末影箱、宠物和坐骑、装备，世界容器照常审计。

### 维度字段

| 字段 | 作用 |
|---|---|
| `id` | 维度 ID，例如 `dimensionmanagement:sky_realm` |
| `enabled` | 是否启用 |
| `source` | `managed` 生成维度，`existing` 只挂规则 |
| `override` | 是否覆盖已有维度，谨慎 |
| `structures` | 是否生成新结构，不影响已有结构 |
| `world_preset` | 世界预设 ID，显式字段优先 |
| `dimension_type` | `mode=existing/preset/raw` |
| `generator` | `type=noise/flat/debug` 或高级 JSON |
| `seed` | 字符串或 `null` |
| `rules` | 难度、游戏模式、刷怪、时间、天气、清理、游戏规则 |
| `content` | 内容策略 |
| `state` | 按维度禁药水效果和自然回血 |
| `isolation` | 网络隔离开关 |
| `travel` | 传送方向开关 |

### 生成器

```json
"generator": {
  "type": "minecraft:noise",
  "settings": "minecraft:overworld",
  "biome_source": {
    "type": "minecraft:multi_noise",
    "preset": "minecraft:overworld"
  }
}
```

flat 示例：

```json
"generator": {
  "type": "minecraft:flat",
  "settings": {
    "layers": [
      { "block": "minecraft:bedrock", "height": 1 },
      { "block": "minecraft:dirt", "height": 3 },
      { "block": "minecraft:grass_block", "height": 1 }
    ],
    "biome": "minecraft:plains"
  }
}
```

flat 的方块 ID 只在服务端启动时校验。

## 4. 内容策略

```json
"content": {
  "default": "deny",
  "unknown": "deny_and_log",
  "mods": {
    "create": "deny",
    "minecraft": "allow"
  },
  "storage_scan": ["somemod:backpack", "othermod:*"],
  "items": {
    "allow": ["minecraft:stone", "minecraft:diamond"],
    "deny": ["create:*", "minecraft:coal_ore"]
  },
  "blocks": { "allow": [], "deny": [] },
  "entities": { "allow": [], "deny": [] },
  "recipes": { "allow": [], "deny": [] },
  "structures": { "allow": [], "deny": [] },
  "loot": { "allow": [], "deny": [] },
  "features": { "allow": [], "deny": [] },
  "biomes": { "allow": [], "deny": [] }
}
```

- `default` 只写 `allow` 或 `deny`，默认 `deny`。
- `unknown` 可写 `allow`、`deny`、`deny_and_log`。
- ID 只支持精确 ID 和 `modid:*`，不支持 `#tag`。
- 建议先 `default=deny`，再按模组和 ID 放行。

### 声明存储容器

`storage_scan` 写物品、方块实体或实体的 ID，告诉模组这些是存储容器，要按 NBT 深扫：

```json
"content": {
  "default": "deny",
  "storage_scan": ["somemod:backpack", "somemod:storage_crate", "othermod:*"]
}
```

- 物品（背包类）按物品组件扫；方块、实体按整体 NBT 扫。
- 命中违禁物品提取进暂存区，并从容器移除，和普通箱子一致。
- 只认 `id + count + components` 形状的物品节点，模组自己包装的格式扫不到。
- 方块实体和实体是整体 NBT 回写，失败会回滚原数据；保守起见先小范围声明验证。
- 已实现 `Container` 或 NeoForge 物品能力的容器不需要声明，本来就会扫。
- 嵌套超过 12 层的整件物品进暂存区，不再往下扫；弩的装填投射物、展示框和盔甲架上的物品也会扫。

### 按维度禁用状态

```json
"state": {
  "natural_regeneration": false,
  "effects": {
    "allow": [],
    "deny": ["minecraft:regeneration", "somemod:*"]
  }
}
```

- `effects.deny` 支持精确 ID 和 `modid:*`，命中就禁用；进入维度时剔除已有药水，并阻止再次获得。
- `effects.allow` 非空时变成白名单，只有列出的效果能用，`deny` 仍然优先。
- `natural_regeneration` 不写就继承，`false` 关闭该维度自然回血。
- 生命、饥饿、饱和度、经验、药水效果本来就按维度各存各的。
- 这条还没在真实客户端验证。

## 5. 规则

```json
"rules": {
  "difficulty": "hard",
  "game_mode": "creative",
  "spawn": {
    "monsters": false,
    "animals": true,
    "patrols": false,
    "phantoms": false,
    "wandering_traders": true
  },
  "time": 6000,
  "weather": "clear",
  "cleanup": "remove",
  "gamerules": {
    "minecraft:keep_inventory": true
  }
}
```

- `difficulty`：`peaceful/easy/normal/hard` 或继承。
- `game_mode`：`survival/creative/adventure/spectator` 或继承。
- `time`：`0-24000` 或继承；时间跟随维度默认时钟。
- `weather`：`clear/rain/thunder` 或继承。
- `cleanup`：`remove/keep/off`；只控制方块清理和区块扫描。`remove` 只清内容策略显式拒绝的方块，被拒实体任何模式下都不出现。
- 实体隔离：被内容策略拒绝的实体不能加入维度，已存在的会被审计清掉；非玩家实体跨维度、玩家带载具或乘客跨维度都按目标维度内容策略拦截，掉落物看顶层物品。安全模式不拦截。
- 游戏规则从 `server.gamerules` 选，布尔填 `true/false`，整数填整数。

## 6. 网络和传送开关

```json
"isolation": {
  "network": true,
  "network_items": true,
  "network_energy": true,
  "network_fluid": true,
  "network_chemical": true
},
"travel": {
  "allow_outgoing": true,
  "allow_incoming": true,
  "other_mods": true,
  "waystones": true
}
```

- `isolation.network=false`：阻断 AE2、Refined Storage、Mekanism 量子纠缠器和 Pipez 的网络传输。
- `network_items/energy/fluid/chemical`：按类型关。
- `travel.allow_outgoing/incoming`：对所有跨维度事件生效。
- `travel.other_mods=false`：只拦非 Waystones 路径。
- `travel.waystones`：Waystones 自己的开关。
- 权限等级 4（OP）管理员不受以上传送开关限制，跳过进出方向、`other_mods`、`waystones`、随行实体和掉落物的内容策略拦截和 Waystones 列表过滤。

## 7. 命令

OP 4 级权限。

```text
/dm list
/dm validate
/dm reload
/dm build
/dm dump
/dm export
/dm weather
/dm audit [数量]
/dm tp <玩家> <维度> [x y z]
/dm debug tp <维度> [x y z]
/dm safe-mode [on|off]
/dm compat
/dm quarantine gui
/dm quarantine menu [页]
/dm quarantine list
/dm quarantine listall
/dm quarantine return <id>
/dm quarantine claim <id>
/dm quarantine transfer <id> <玩家>
/dm quarantine destroy <id>
```

## 8. 暂存区流程

- 违禁物品进入暂存区，不直接删除。
- `/dm quarantine gui` 打开界面。
- `/dm quarantine list` 看自己的条目。
- `return` 交给在线原玩家，进其当前维度背包（不会传回来源维度）；`claim` 自己领到当前维度背包；`transfer` 转给别人；`destroy` 销毁。
- 部分返还后剩余数量保留。
- 暂存区文件：
  ```text
  <world>/dimension-management/quarantine/store.nbt
  <world>/dimension-management/quarantine/pending.nbt
  <world>/dimension-management/quarantine/pending-auto.nbt
  <world>/dimension-management/quarantine/quarantine.log
  ```

## 9. 安全模式和故障处理

- 配置损坏或内容 ID 校验失败会进入安全模式，不覆盖原文件。
- `/dm safe-mode` 查看状态。
- 修好配置后 `/dm safe-mode off`。
- `/dm validate` 看具体错误。
- `/dm build` 重新生成数据包，重启后生效。
- 玩家物品被收走：`/dm quarantine menu` 或 `/dm quarantine gui` 查。
- 维度没生效：确认 `source`、`enabled`、`generator`，再 `/dm build` 和重启。

## 10. 兼容和边界

| 模组 | 状态 |
|---|---|
| Waystones | 选择器和服务端双过滤，已实现未实机 |
| AE2 | 网格存储按维度过滤物品/流体，已实现未实机 |
| Refined Storage | 网络根存储按维度过滤，已实现未实机 |
| Pipez | 物品按内容策略，能量/流体/气体按开关，已实现未实机 |
| Lootr | 库存写入和生成后过滤，已实现未实机 |
| Mekanism | 量子纠缠器总开关、QIO 入口拦截，部分 |
| Create | 26.1.2 没有发布，无法接管 contraption |
| 墓碑/灵魂绑定 | Clone 最后按目标维度清洗，已实现未实机 |
| 其他传送 | `EntityTravelToDimensionEvent` 统一拦截，已实现未实机 |

没有对应模组时，这些兼容层不会加载，也不会成为必装依赖。

## 11. 发布前检查

- 备份世界。
- 确认服务端和客户端都装同版本。
- 不要在没备份的生产存档直接试。
- 这是 Alpha，不是稳定版。
