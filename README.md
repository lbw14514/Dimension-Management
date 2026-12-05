# Dimension Management UI

外部 Windows 桌面配置编辑器，读写 Dimension Management 模组的 JSON 配置。这里不是模组本体，模组代码在 `mod` 分支。

作者：雾雨卢本伟

## 能做什么

- 选择模组配置目录或世界目录
- 读取 `dimensions/**/*.json` 和 `worldgen.json`
- 逐维度编辑启用、结构生成、种子、维度类型、生成器设置、生物群系预设
- 新建维度模板
- 保存写回原 JSON，保留未知字段
- 结构开关写 `worldgen.json`，不删除已经生成的结构

## 构建

需要 CMake 3.20 以上和 C++20 编译器，构建不联网。

MinGW：

```powershell
cmake -S . -B build -G "MinGW Makefiles" -DCMAKE_BUILD_TYPE=Release
cmake --build build
```

MSVC：

```powershell
cmake -S . -B build -G "Visual Studio 17 2022" -A x64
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

## 使用

运行 `build/dmui.exe`（MinGW）或 `build/Release/dmui.exe`（MSVC）。

配置目录可以选：

- 客户端：`.minecraft/config/dimension-management`
- 服务器：`config/dimension-management`
- 世界：`saves/<world>`，程序会自动进入 `dimension-management`

种子按字符串保存，和模组配置一致。世界目录里的结构开关是世界自己的冻结副本，改全局 `worldgen.json` 不会回头影响旧世界。

维度生成配置只在全局 `config/dimension-management/dimensions` 下生效。选世界目录时主要改 `worldgen.json`，在世界目录里新建的维度配置模组不会读取。

## 配置文件

`worldgen.json`：

```json
{
  "schema_version": 1,
  "dimensions": {
    "minecraft:overworld": { "structures": true },
    "dimensionmanagement:sky_realm": { "structures": false }
  }
}
```

维度配置示例：

```json
{
  "id": "dimensionmanagement:sky_realm",
  "enabled": true,
  "source": "managed",
  "dimension_type": { "mode": "existing", "id": "minecraft:overworld" },
  "generator": {
    "type": "minecraft:noise",
    "settings": "minecraft:overworld",
    "biome_source": { "type": "minecraft:multi_noise", "preset": "minecraft:overworld" }
  },
  "seed": null,
  "rules": {},
  "content": {},
  "isolation": {},
  "travel": {}
}
```

## 依赖

- `third_party/nlohmann/json.hpp` 3.11.2，MIT，许可证见 `third_party/nlohmann/LICENSE.MIT`
- Windows 系统库：`comctl32`、`shell32`、`ole32`、`uuid`
