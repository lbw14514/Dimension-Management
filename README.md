# Dimension Management

把原版维度、模组维度、世界生成、逐维度规则、内容限制、传送和数据隔离收进一套配置的 NeoForge 模组。

> **免责声明**
>
> 这不是 Mojang、NeoForge 或 Waystones 的官方项目，和它们没有隶属关系。
>
> 当前是 `0.1.0-alpha.5` 测试版，只适合测试和备份过的存档。任何维度、世界生成、玩家状态相关改动，动手前先备份。
>
> 改 `min_y`、`height`、维度类型、覆盖模组维度这几类操作有明确的数据损坏风险。

**作者** 宇佐煎香鱼  
**目标版本** Minecraft 26.1.2 / NeoForge 26.1.2.x / Java 25  
**当前状态** 开发服务器和构建已通过；真实客户端、崩溃恢复、专用服务器和部分模组兼容还没有完整实机验证

---

# 第一部分 普通使用者

## 这是什么

原版的维度、生成器、规则、内容限制和传送设置分散在数据包、模组配置和命令里。这个模组把它们收进一个文件：

```text
config/dimension-management/runtime-dimensions.json
```

改完配置后重启服务器，模组会生成或接管对应维度。你也可以用外部 Windows 编辑器 `dmui.exe` 改，不用手写 JSON。

它适合：

- 整合包作者统一管理几十个维度
- 按维度禁掉某些模组、物品、方块、实体、群系、结构、配方或战利品
- 让不同维度有独立难度、游戏模式、刷怪、时间、天气
- 把违禁物品暂存起来而不是直接删除

它不负责：

- 删除注册表里的物品或方块
- 替代模组自己的传送实现
- 在没有对应模组时凭空兼容它的网络或容器

## 安装

1. 备份世界。
2. 安装 Minecraft 26.1.2 和 NeoForge 26.1.2.130 或同小版本。
3. 安装 Java 25。
4. 把 `dimensionmanagement-0.1.0-alpha.5.jar` 放进 `mods/`。
5. 启动一次服务器，生成 `config/dimension-management/runtime-dimensions.json`。
6. 改配置或用 `dmui.exe` 编辑。
7. 重启服务器。

Waystones、AE2、Refined Storage、Mekanism、Pipez、Lootr 都是可选的。没装就不会加载对应兼容层。

## 用外部编辑器改配置

1. 服务端先启动一次，生成运行时配置。
2. 打开 `dmui.exe`，选择 `config/dimension-management/runtime-dimensions.json`。
3. 改世界类型、维度类型、游戏模式、结构和种子；生成器和内容策略在高级/独立窗口里。
4. 保存，把文件放回服务端同一位置。
5. 重启服务器，或先 `/dm validate` 再 `/dm reload`。

详细步骤和字段见 `QUICK_REFERENCE.md`。

## 主要功能

| 功能 | 说明 |
|---|---|
| 逐维度生成 | 生成 `managed` 维度，或接管已有 `existing` 维度 |
| 世界预设 | 用 `world_preset` 套噪声、维度类型和生成器模板 |
| 逐维度规则 | 难度、游戏模式、刷怪、时间、天气、清理模式、游戏规则 |
| 内容策略 | 按模组、物品、方块、实体、群系、结构、配方、战利品逐项允许或拒绝 |
| 隔离仓库 | 违禁物品进暂存区，不直接删除；支持返还、领取、转移、销毁 |
| 审计和清理 | 定期扫描容器、实体背包、物品处理器；被拒实体不出现也不给跨维度，方块按 cleanup 模式清理显式拒绝内容 |
| 玩家状态隔离 | 背包、经验、生命、饥饿、药水、末影箱、Curios 按维度保存 |
| 崩溃恢复 | 玩家状态和暂存区写 sidecar 和 WAL，尽量在强杀后恢复 |
| 传送控制 | Waystones 和其他跨维度事件按方向拦截；被目标维度拒绝的实体、乘客、载具和违禁掉落物一律拦；OP 4 管理员免禁 |
| 模组兼容 | AE2、Refined Storage、Pipez 网络过滤；Lootr 战利品过滤；Mekanism 部分支持 |

## 命令速查

命令需要 OP 4 级权限。

| 命令 | 作用 |
|---|---|
| `/dm list` | 列出维度 |
| `/dm validate` | 校验配置 |
| `/dm reload` | 重载配置；世界生成改动仍需重启或 `/dm build` |
| `/dm build` | 重新生成数据包 |
| `/dm dump` | 显示配置目录、维度数量和错误 |
| `/dm export` | 刷新服务端环境并保留维度配置 |
| `/dm weather` | 查看各维度天气 |
| `/dm audit [数量]` | 查看暂存区审计日志 |
| `/dm tp <玩家> <维度> [x y z]` | 传送玩家 |
| `/dm debug tp <维度> [x y z]` | OP 调试：把自己传到目标维度 |
| `/dm safe-mode [on\|off]` | 查看或切换安全模式 |
| `/dm compat` | 查看兼容清单和加载状态 |
| `/dm quarantine gui` | 打开暂存区界面 |
| `/dm quarantine menu [页]` | 聊天栏暂存区菜单 |
| `/dm quarantine list` | 列出自己的暂存条目 |
| `/dm quarantine listall` | 列出全部暂存条目 |
| `/dm quarantine return <id>` | 交给在线原玩家，进其当前维度的背包 |
| `/dm quarantine claim <id>` | 自己领到当前维度的背包 |
| `/dm quarantine transfer <id> <玩家>` | 转移给其他玩家 |
| `/dm quarantine destroy <id>` | 销毁条目 |

## 配置示例

```json
{
  "schema_version": 2,
  "player_scan": { "exempt_permission_level": 2 },
  "dimensions": [
    {
      "id": "dimensionmanagement:sky_realm",
      "enabled": true,
      "source": "managed",
      "structures": false,
      "world_preset": "minecraft:normal",
      "rules": {
        "difficulty": "hard",
        "game_mode": "creative",
        "spawn": { "monsters": false, "animals": true },
        "time": 6000,
        "weather": "clear",
        "cleanup": "remove",
        "gamerules": { "minecraft:keep_inventory": true }
      },
      "content": { "default": "deny", "storage_scan": ["somemod:backpack"] },
      "state": { "natural_regeneration": false, "effects": { "deny": ["minecraft:regeneration"] } },
      "isolation": { "network": true },
      "travel": { "allow_outgoing": true, "allow_incoming": true }
    }
  ]
}
```

规则：

- `source=managed` 会生成维度，必须填 `generator`。
- `source=existing` 只挂规则、内容和结构开关，不生成维度。
- `world_preset` 只在维度类型或生成器缺失时生效，显式字段优先。
- `content.default` 建议先设 `deny`，再按模组或 ID 放行。
- `content` 里的 ID 只支持精确 ID 和 `modid:*`，不支持 `#tag`。
- `content.storage_scan` 声明存储容器，写物品、方块或实体 ID；模组按 NBT 深扫并把违禁物品移进暂存区，和普通容器行为一致。
- `player_scan.exempt_permission_level` 写 0 到 4，权限等级达到这个值的管理员跳过玩家物品扫描（背包、饰品、末影箱、宠物和坐骑、装备），世界里的容器照常审计；0 表示谁都不豁免，安全模式不豁免。
- `state.effects.deny` 按维度禁用药水效果，精确 ID 和 `modid:*` 都支持；`allow` 非空时变成白名单。`state.natural_regeneration` 控制该维度自然回血。
- `isolation.network=false` 会阻断 AE2、Refined Storage、Mekanism 量子纠缠器和 Pipez 的网络传输。
- `travel.allow_outgoing`、`travel.allow_incoming` 对所有跨维度事件生效。
- 权限等级 4（OP）的管理员不受传送开关限制，跳过进出方向、`other_mods`、`waystones`、随行实体和掉落物的内容策略拦截，Waystones 选择列表也不过滤该管理员。

完整字段见 `QUICK_REFERENCE.md`。

## 已知限制

- 这是 Alpha，不是稳定版。不要在没备份的生产存档直接试。
- 玩家实际登录、切维度、死亡、重生、强杀恢复还没有完整实机测试。
- 暂存区 GUI 分页、返还、领取、转移、销毁点击还没有真实客户端测试。
- Refined Storage、Lootr、Mekanism 的深度兼容只做了构建和启动冒烟，没有游戏内搭网络验证。
- 自动入仓崩溃恢复、原始 NBT 在未知模组恢复后的解析、12 层嵌套容器、远处宠物背包还没有实机验证。
- 被内容策略拒绝的实体不会出现在维度里，实体加入拦截和审计清理不受 cleanup 模式影响；方块清理仍受 cleanup 模式限制，且只清显式拒绝的方块。
- 非玩家实体跨维度和玩家带着载具、乘客一起跨维度都按目标维度内容策略检查，掉落物检查顶层物品；安全模式不拦截。
- 宠物和坐骑只扫同维度已加载区块，不主动加载远处区块。
- 嵌套容器超过 12 层时整件进暂存区，不再继续往下扫。
- 弩已装填的投射物、展示框挂的物品、盔甲架装备也会扫。
- `state` 的效果禁用还没在真实客户端验证；玩家状态隔离本身沿用原有 vitals。
- `storage_scan` 深扫只认 `id + count + components` 形状的物品节点；模组自定义包装格式扫不到。方块实体和实体是整体 NBT 回写，失败会回滚原数据。
- Create 在 26.1.2 没有发布，只有 1.21.1，不能做编译级 contraption 接管；装了旧版 Create 也进不了 26.1.2 服务器。
- 只支持 26.1.2，不兼容 1.21.x。
- 当前没有做 TPS 回归和正式 P0/P1 审查。

## 出问题先看

- 配置坏：服务端会进入安全模式，不会覆盖原文件。用 `/dm safe-mode` 查看，修好后再 `/dm safe-mode off`。
- 维度没生效：`/dm validate`、`/dm build`，然后重启。
- 玩家物品被收走：用 `/dm quarantine menu` 或 `/dm quarantine gui` 查看，返还或领取到玩家当前维度背包。
- 网络还能跨维度：确认对应模组已装、维度配置里的 `isolation.network*` 没被关掉，并看 `/dm compat`。

---

# 第二部分 开发者

仓库分支：

- `mod`：NeoForge 模组
- `ui`：Windows C++ 配置编辑器

模组构建：

```powershell
$env:JAVA_HOME='C:\Program Files\graalvm-jdk-25.0.3+9.1'
.\gradlew.bat build --console=plain --no-daemon
```

UI 构建：

```powershell
cmake -S . -B build -G "MinGW Makefiles" -DCMAKE_BUILD_TYPE=Release
cmake --build build
ctest --test-dir build --output-on-failure
```

兼容清单和逐模组状态在 `COMPATIBILITY.md`。运行时配置在 `config/dimension-management/runtime-dimensions.json`，`schema_version` 为 2。

## 许可

MIT，见 `LICENSE`。
