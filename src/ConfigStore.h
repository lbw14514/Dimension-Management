#pragma once

#include <filesystem>
#include <string>
#include <vector>

#include <nlohmann/json.hpp>

namespace dmui {

struct ModEntry {
    std::string id;
    std::string name;
    std::string version;
};

struct ExistingDimension {
    std::string id;
    std::string dimensionType;
    bool loaded = false;
};

struct GameruleInfo {
    std::string id;
    std::string type;
};

struct ServerEnvironment {
    std::string minecraftVersion;
    std::string neoforgeVersion;
    std::vector<ModEntry> mods;
    std::vector<std::string> dimensionTypes;
    std::vector<std::string> noiseSettings;
    std::vector<std::string> biomePresets;
    std::vector<std::string> worldPresets;
    std::vector<std::string> items;
    std::vector<std::string> blocks;
    std::vector<std::string> entities;
    std::vector<std::string> structures;
    std::vector<std::string> features;
    std::vector<std::string> biomes;
    std::vector<ExistingDimension> existingDimensions;
    std::vector<GameruleInfo> gamerules;
};

// 模组列表合并 server.mods 和内容命名空间 防止服务端 mod 列表缺项导致新模组看不到
std::vector<std::string> collectModIds(const ServerEnvironment& environment);

struct DimensionEntry {
    nlohmann::ordered_json config;
    bool structures = true;

    std::string id() const;
    bool enabled() const;
    std::string source() const;
    std::string typeMode() const;
    std::string typeValue() const;
    bool hasGenerator() const;
    std::string generatorType() const;
    std::string generatorSettings() const;
    std::string biomePreset() const;
    std::string worldPreset() const;
    std::string seed() const;
};

class ConfigStore {
public:
    using json = nlohmann::ordered_json;

    explicit ConfigStore(std::filesystem::path file);

    bool load();
    bool save();

    const std::filesystem::path& file() const { return file_; }
    const std::string& lastError() const { return lastError_; }
    const ServerEnvironment& environment() const { return environment_; }

    std::vector<DimensionEntry>& dimensions() { return dimensions_; }
    const std::vector<DimensionEntry>& dimensions() const { return dimensions_; }

    std::string nextDimensionId() const;
    bool addDimension(const std::string& id, std::string& error);
    void removeDimension(size_t index);
    bool validate(std::string& error) const;

    int exemptPermissionLevel() const { return exemptPermissionLevel_; }
    void setExemptPermissionLevel(int level);

    static bool isValidId(const std::string& id);

private:
    friend struct DimensionEntry;

    std::filesystem::path file_;
    json root_;
    json defaults_;
    ServerEnvironment environment_;
    std::vector<DimensionEntry> dimensions_;
    std::string lastError_;
    int exemptPermissionLevel_ = 0;

    static bool readJson(const std::filesystem::path& file, json& out, std::string& error);
    static bool writeJson(const std::filesystem::path& file, const json& value, std::string& error);
    static std::string stringValue(const json& object, const char* key, const std::string& fallback = {});
    static bool boolValue(const json& object, const char* key, bool fallback);
    static std::vector<std::string> stringArray(const json& object, const char* key);
};

} // namespace dmui
