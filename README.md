# Dimension Management UI

外部 Windows 桌面配置编辑器，读写 Dimension Management 模组的单文件运行时配置。这里不是模组本体，模组代码在 `mod` 分支。

作者：宇佐煎香鱼

## 工作流

1. 服务端先启动一次，mod 生成 `config/dimension-management/runtime-dimensions.json`。
2. 用这个界面打开文件。
3. 逐维度改开关、来源、种子、维度类型、世界预设、生成器、生物群系预设，以及规则/难度、传送开关。
4. 保存，把文件放回服务端同一个位置。
5. 重启服务端，mod 读取文件并生成数据包。

## 能做什么

- 读取单文件里的服务端环境：Minecraft/NeoForge 版本、mod 列表、维度类型、噪声设置、群系预设、世界预设、已有维度
- 维度列表、新建维度、删除维度
- 逐维度开关：启用、结构生成
- 逐维度字段：来源、种子、维度类型模式、维度类型 ID/preset、世界预设、生成器、生物群系预设
- 世界预设下拉，只写 `world_preset`，由 mod 解析模板
- 生成器窗口：noise、flat 层列表、debug、自定义高级 JSON
- 规则/难度窗口：难度、游戏模式、刷怪开关、时间、天气、清理模式、游戏规则列表
- 游戏规则从 `server.gamerules` 下拉选择，支持布尔和整数
- 维度类型、生成器设置、生物群系预设从服务端环境下拉选择，也可以手输
- 传送窗口：逐维度配置允许离开、允许进入、其他模组、Waystones 四个开关
- 玩家扫描窗口：选择管理员扫描豁免的权限等级 0 到 4
- 保存时保留 `server`、`defaults` 和未知字段

## 构建

需要 CMake 3.20 以上和 C++20 编译器，构建不联网。

MinGW：

```powershell
cmake -S . -B build -G "MinGW Makefiles" -DCMAKE_BUILD_TYPE=Release
cmake --build build
```

MSVC：

```powershell
cmake -S . -B build
cmake --build build --config Release
```

测试：

```powershell
ctest --test-dir build --output-on-failure
```

MSVC 多配置加 `-C Release`：

```powershell
ctest --test-dir build -C Release --output-on-failure
```

运行 `build/dmui.exe`（MinGW）或 `build/Release/dmui.exe`（MSVC）。

## 配置字段

核心结构：

```json
{
  "schema_version": 2,
  "server": {
    "minecraft_version": "26.1.2",
    "neoforge_version": "26.1.2.130",
    "mods": [],
    "dimension_types": [],
    "noise_settings": [],
    "biome_presets": [],
    "world_presets": [],
    "existing_dimensions": [],
    "gamerules": []
  },
  "defaults": {
    "content": { "default": "deny" }
  },
  "dimensions": [
    {
      "id": "dimensionmanagement:sky_realm",
      "enabled": true,
      "source": "managed",
      "override": false,
      "structures": false,
      "world_preset": "minecraft:normal",
      "dimension_type": { "mode": "existing", "id": "minecraft:overworld" },
      "generator": {
        "type": "minecraft:noise",
        "settings": "minecraft:overworld",
        "biome_source": { "type": "minecraft:multi_noise", "preset": "minecraft:overworld" }
      },
      "seed": null,
      "rules": {
        "difficulty": "hard",
        "game_mode": "creative",
        "spawn": { "monsters": false, "animals": true },
        "time": 6000,
        "weather": "clear",
        "cleanup": "remove",
        "gamerules": { "minecraft:keep_inventory": true }
      },
      "content": { "default": "deny" },
      "isolation": {},
      "travel": {
        "allow_outgoing": true,
        "allow_incoming": true,
        "other_mods": true,
        "waystones": true
      }
    }
  ]
}
```

规则：

- `source=managed`：mod 生成这个维度，必须填 `generator`。
- `source=existing`：只挂规则、内容和结构开关，不生成维度。
- `structures`：是否生成新结构。只影响新结构起点，不删除已有结构。
- `world_preset`：可选模板 ID。只在 `dimension_type` 或 `generator` 缺失时生效，显式字段始终优先。
- `seed`：字符串或 `null`。
- `dimension_type.mode`：`existing` 用 `id`，`preset` 用 `preset`，`raw` 直接保留原对象。
- `server` 段由 mod 在服务端重启时刷新，界面不要依赖这里的修改。
- 单文件损坏时服务端进入安全模式，不会覆盖原文件。
- 生成器窗口、世界预设和逐维度保存只保证编译和单测，没有做真实客户端点击验证。
- flat 的方块 ID 只能手输，服务端启动时才校验注册表。

## 世界预设和生成器

世界预设下拉只写 `world_preset` ID，界面不展开模板。mod 会按维度 ID 在预设里找同名 `LevelStem`，找不到才用预设主世界模板。想直接用预设时，把维度类型和生成器留空；显式字段始终优先。

点 `生成器…` 打开生成器窗口：

- noise：噪声设置、群系预设
- flat：层列表（方块 ID、高度）、群系、结构/湖泊/特征开关
- debug：只写 `type=minecraft:debug`
- 高级 JSON：直接编辑完整 generator 对象，点确定时以 JSON 为准

主界面的生成器设置和生物群系预设只在 `minecraft:noise` 时启用，避免把 flat/debug 的 settings 覆盖成字符串。

## 规则/难度

选中维度后点 `规则/难度`：

- 难度：继承、和平、简单、普通、困难。
- 游戏模式：继承、生存、创造、冒险、旁观；服务端在登录和切维度时应用。
- 刷怪：怪物、动物、巡逻队、幻翼、流浪商人。勾选=开，取消=关，半选=继承。
- 时间：继承、白天、中午、日落、夜晚、午夜、自定义；自定义填 0-24000。时间跟随维度默认时钟。
- 天气：继承、晴朗、下雨、雷暴。
- 清理：remove、keep、off。remove 只清内容策略显式拒绝的方块和实体。
- 游戏规则：从 `server.gamerules` 选规则 ID，填值后添加/更新；选中列表行可以改值或删除。布尔规则填 true/false，整数规则填整数。

规则改完点确定，回到主界面再点保存才会写入单文件。`server.gamerules` 由 mod 在服务端启动时刷新，界面里的环境列表只读。

## 传送

选中维度后点 `传送`：

- `allow_outgoing`：允许从该维度离开。
- `allow_incoming`：允许进入该维度。
- `other_mods`：非 Waystones 的跨维度传送是否受开关限制。
- `waystones`：Waystones 传送开关。
- 两个维度之间传送需要离开方允许离开且进入方允许进入；字段未写时默认允许。
- 权限等级 4（OP）的管理员不受这些开关、内容策略传送拦截和 Waystones 列表过滤限制。
- 结果写到当前维度的 `travel` 对象，保存后生效，需要重启服务端。

## 玩家扫描

主界面点 `玩家扫描`：

- 选择管理员扫描豁免的权限等级，0 表示谁都不豁免，1 到 4 对应原版权限等级。
- 达到所选等级的玩家不再扫描背包、饰品、末影箱、宠物和坐骑、装备。
- 世界里的方块实体和实体照常审计；安全模式不豁免。
- 结果写到根节点 `player_scan.exempt_permission_level`，保存后生效，需要重启服务端。

## 依赖

- `third_party/nlohmann/json.hpp` 3.11.2，MIT，许可证见 `third_party/nlohmann/LICENSE.MIT`
- Windows 系统库：`comctl32`、`comdlg32`、`shell32`、`ole32`、`uuid`
