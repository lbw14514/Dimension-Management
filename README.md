# Dimension Management UI

外部 Windows 桌面配置编辑器，读写 Dimension Management 模组的单文件运行时配置。这里不是模组本体，模组代码在 `mod` 分支。

作者：雾雨卢本伟

## 工作流

1. 服务端先启动一次，mod 生成 `config/dimension-management/runtime-dimensions.json`。
2. 用这个界面打开文件。
3. 逐维度改开关、来源、种子、维度类型、生成器设置和生物群系预设。
4. 保存，把文件放回服务端同一个位置。
5. 重启服务端，mod 读取文件并生成数据包。

## 能做什么

- 读取单文件里的服务端环境：Minecraft/NeoForge 版本、mod 列表、维度类型、噪声设置、群系预设、世界预设、已有维度
- 维度列表、新建维度、删除维度
- 逐维度开关：启用、结构生成
- 逐维度字段：来源、种子、维度类型模式、维度类型 ID/preset、生成器设置、生物群系预设
- 维度类型、生成器设置、生物群系预设从服务端环境下拉选择，也可以手输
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
    "existing_dimensions": []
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
    }
  ]
}
```

规则：

- `source=managed`：mod 生成这个维度，必须填 `generator`。
- `source=existing`：只挂规则、内容和结构开关，不生成维度。
- `structures`：是否生成新结构。只影响新结构起点，不删除已有结构。
- `seed`：字符串或 `null`。
- `dimension_type.mode`：`existing` 用 `id`，`preset` 用 `preset`，`raw` 直接保留原对象。
- `server` 段由 mod 在服务端重启时刷新，界面不要依赖这里的修改。
- 单文件损坏时服务端进入安全模式，不会覆盖原文件。

## 依赖

- `third_party/nlohmann/json.hpp` 3.11.2，MIT，许可证见 `third_party/nlohmann/LICENSE.MIT`
- Windows 系统库：`comctl32`、`comdlg32`、`shell32`、`ole32`、`uuid`
