#include "ConfigStore.h"

#include <windows.h>

#include <algorithm>
#include <cstddef>
#include <fstream>
#include <regex>
#include <set>
#include <sstream>

namespace dmui {
namespace {

constexpr int kSchemaVersion = 2;

std::string pathText(const std::filesystem::path& path) {
    const std::u8string utf8 = path.u8string();
    return std::string(reinterpret_cast<const char*>(utf8.c_str()), utf8.size());
}

std::string firstOr(const std::vector<std::string>& values, const std::string& fallback) {
    return values.empty() ? fallback : values.front();
}

} // namespace

std::string DimensionEntry::id() const {
    return ConfigStore::stringValue(config, "id");
}

bool DimensionEntry::enabled() const {
    return ConfigStore::boolValue(config, "enabled", true);
}

std::string DimensionEntry::source() const {
    return ConfigStore::stringValue(config, "source", "managed");
}

std::string DimensionEntry::typeMode() const {
    const auto typeIt = config.find("dimension_type");
    if (typeIt == config.end() || !typeIt->is_object()) {
        return "existing";
    }
    const std::string mode = ConfigStore::stringValue(*typeIt, "mode", "existing");
    return mode.empty() ? "existing" : mode;
}

std::string DimensionEntry::typeValue() const {
    const auto typeIt = config.find("dimension_type");
    if (typeIt == config.end() || !typeIt->is_object()) {
        return {};
    }
    const std::string mode = typeMode();
    if (mode == "preset") {
        return ConfigStore::stringValue(*typeIt, "preset");
    }
    return ConfigStore::stringValue(*typeIt, "id");
}

bool DimensionEntry::hasGenerator() const {
    const auto generatorIt = config.find("generator");
    return generatorIt != config.end()
            && generatorIt->is_object()
            && generatorIt->contains("type");
}

std::string DimensionEntry::generatorType() const {
    const auto generatorIt = config.find("generator");
    if (generatorIt == config.end() || !generatorIt->is_object()) {
        return {};
    }
    return ConfigStore::stringValue(*generatorIt, "type");
}

std::string DimensionEntry::generatorSettings() const {
    const auto generatorIt = config.find("generator");
    if (generatorIt == config.end() || !generatorIt->is_object()) {
        return {};
    }
    return ConfigStore::stringValue(*generatorIt, "settings");
}

std::string DimensionEntry::biomePreset() const {
    const auto generatorIt = config.find("generator");
    if (generatorIt == config.end() || !generatorIt->is_object()) {
        return {};
    }
    const auto biomeIt = generatorIt->find("biome_source");
    if (biomeIt == generatorIt->end() || !biomeIt->is_object()) {
        return {};
    }
    return ConfigStore::stringValue(*biomeIt, "preset");
}

std::string DimensionEntry::worldPreset() const {
    return ConfigStore::stringValue(config, "world_preset");
}

std::string DimensionEntry::seed() const {
    const auto seedIt = config.find("seed");
    if (seedIt == config.end() || seedIt->is_null()) {
        return {};
    }
    if (seedIt->is_string()) {
        return seedIt->get<std::string>();
    }
    return seedIt->dump();
}

ConfigStore::ConfigStore(std::filesystem::path file)
        : file_(std::move(file)) {
}

bool ConfigStore::load() {
    lastError_.clear();
    root_ = json::object();
    defaults_ = json::object();
    environment_ = ServerEnvironment{};
    dimensions_.clear();
    exemptPermissionLevel_ = 0;

    json parsed;
    std::string error;
    if (!readJson(file_, parsed, error)) {
        lastError_ = "读取 " + pathText(file_) + " 失败：" + error;
        return false;
    }
    if (!parsed.is_object()) {
        lastError_ = pathText(file_) + " 根节点必须是 JSON 对象";
        return false;
    }
    root_ = std::move(parsed);

    const auto versionIt = root_.find("schema_version");
    if (versionIt == root_.end()
            || !versionIt->is_number_integer()
            || versionIt->get<int>() != kSchemaVersion) {
        lastError_ = "schema_version 必须是 " + std::to_string(kSchemaVersion);
        return false;
    }

    if (const auto serverIt = root_.find("server"); serverIt != root_.end() && serverIt->is_object()) {
        const json& server = *serverIt;
        environment_.minecraftVersion = stringValue(server, "minecraft_version");
        environment_.neoforgeVersion = stringValue(server, "neoforge_version");
        environment_.dimensionTypes = stringArray(server, "dimension_types");
        environment_.noiseSettings = stringArray(server, "noise_settings");
        environment_.biomePresets = stringArray(server, "biome_presets");
        environment_.worldPresets = stringArray(server, "world_presets");
        environment_.items = stringArray(server, "items");
        environment_.blocks = stringArray(server, "blocks");
        environment_.entities = stringArray(server, "entities");
        environment_.structures = stringArray(server, "structures");
        environment_.features = stringArray(server, "features");
        environment_.biomes = stringArray(server, "biomes");

        if (const auto modsIt = server.find("mods"); modsIt != server.end() && modsIt->is_array()) {
            for (const auto& modJson : *modsIt) {
                if (!modJson.is_object()) {
                    continue;
                }
                ModEntry mod;
                mod.id = stringValue(modJson, "id");
                mod.name = stringValue(modJson, "name");
                mod.version = stringValue(modJson, "version");
                if (!mod.id.empty()) {
                    environment_.mods.push_back(std::move(mod));
                }
            }
        }

        if (const auto existingIt = server.find("existing_dimensions");
                existingIt != server.end() && existingIt->is_array()) {
            for (const auto& dimensionJson : *existingIt) {
                if (!dimensionJson.is_object()) {
                    continue;
                }
                ExistingDimension dimension;
                dimension.id = stringValue(dimensionJson, "id");
                dimension.dimensionType = stringValue(dimensionJson, "dimension_type");
                dimension.loaded = boolValue(dimensionJson, "loaded", false);
                if (!dimension.id.empty()) {
                    environment_.existingDimensions.push_back(std::move(dimension));
                }
            }
        }

        if (const auto gamerulesIt = server.find("gamerules");
                gamerulesIt != server.end() && gamerulesIt->is_array()) {
            for (const auto& gameruleJson : *gamerulesIt) {
                if (!gameruleJson.is_object()) {
                    continue;
                }
                GameruleInfo gamerule;
                gamerule.id = stringValue(gameruleJson, "id");
                gamerule.type = stringValue(gameruleJson, "type");
                if (!gamerule.id.empty()) {
                    environment_.gamerules.push_back(std::move(gamerule));
                }
            }
        }
    }

    if (const auto defaultsIt = root_.find("defaults"); defaultsIt != root_.end() && defaultsIt->is_object()) {
        defaults_ = *defaultsIt;
    }

    if (const auto scanIt = root_.find("player_scan");
            scanIt != root_.end() && scanIt->is_object()) {
        const auto levelIt = scanIt->find("exempt_permission_level");
        if (levelIt != scanIt->end() && levelIt->is_number_integer()) {
            const int level = levelIt->get<int>();
            if (level >= 0 && level <= 4) {
                exemptPermissionLevel_ = level;
            }
        }
    }

    const auto dimensionsIt = root_.find("dimensions");
    if (dimensionsIt == root_.end() || !dimensionsIt->is_array()) {
        lastError_ = pathText(file_) + " 的 dimensions 必须是数组";
        return false;
    }

    std::ostringstream warnings;
    int index = 0;
    for (const auto& dimensionJson : *dimensionsIt) {
        const int current = index++;
        if (!dimensionJson.is_object()) {
            warnings << "dimensions[" << current << "] 不是对象\n";
            continue;
        }
        DimensionEntry entry;
        entry.config = dimensionJson;
        entry.structures = boolValue(dimensionJson, "structures", true);
        if (entry.id().empty()) {
            warnings << "dimensions[" << current << "] 缺少 id\n";
            continue;
        }
        dimensions_.push_back(std::move(entry));
    }

    lastError_ = warnings.str();
    while (!lastError_.empty() && lastError_.back() == '\n') {
        lastError_.pop_back();
    }
    return true;
}

bool ConfigStore::save() {
    lastError_.clear();
    std::string error;
    if (!validate(error)) {
        lastError_ = error;
        return false;
    }

    json dimensions = json::array();
    for (const DimensionEntry& entry : dimensions_) {
        json config = entry.config;
        config["id"] = entry.id();
        config["structures"] = entry.structures;
        if (!config.contains("source")) {
            config["source"] = "managed";
        }
        dimensions.push_back(std::move(config));
    }

    root_["schema_version"] = kSchemaVersion;
    root_["dimensions"] = std::move(dimensions);

    if (!root_["player_scan"].is_object()) {
        root_["player_scan"] = json::object();
    }
    root_["player_scan"]["exempt_permission_level"] = exemptPermissionLevel_;

    if (!writeJson(file_, root_, error)) {
        lastError_ = "写入 " + pathText(file_) + " 失败：" + error;
        return false;
    }
    return true;
}

std::string ConfigStore::nextDimensionId() const {
    for (int index = 1; index < 10000; ++index) {
        const std::string id = "dimensionmanagement:new_dimension_" + std::to_string(index);
        bool exists = false;
        for (const DimensionEntry& entry : dimensions_) {
            if (entry.id() == id) {
                exists = true;
                break;
            }
        }
        if (!exists) {
            return id;
        }
    }
    return "dimensionmanagement:new_dimension";
}

bool ConfigStore::addDimension(const std::string& id, std::string& error) {
    error.clear();
    if (!isValidId(id)) {
        error = "维度 ID 必须是小写 namespace:path，不能包含 ..";
        return false;
    }
    for (const DimensionEntry& entry : dimensions_) {
        if (entry.id() == id) {
            error = "维度已经存在：" + id;
            return false;
        }
    }

    json config = json::object();
    config["id"] = id;
    config["enabled"] = true;
    config["source"] = "managed";
    config["override"] = false;
    config["structures"] = true;

    json dimensionType = json::object();
    dimensionType["mode"] = "existing";
    dimensionType["id"] = firstOr(environment_.dimensionTypes, "minecraft:overworld");
    config["dimension_type"] = dimensionType;

    // 默认和原版“正常”一致，不再拼 noise+biome 组合，避免拼出全水世界
    config["world_preset"] = "minecraft:normal";
    config["seed"] = nullptr;
    config["rules"] = json::object();
    if (const auto defaultsContent = defaults_.find("content");
            defaultsContent != defaults_.end() && defaultsContent->is_object()) {
        config["content"] = *defaultsContent;
    } else {
        json content = json::object();
        content["default"] = "deny";
        config["content"] = content;
    }
    config["isolation"] = json::object();
    config["travel"] = json::object();

    DimensionEntry entry;
    entry.config = std::move(config);
    entry.structures = true;
    dimensions_.push_back(std::move(entry));
    return true;
}

void ConfigStore::removeDimension(size_t index) {
    if (index < dimensions_.size()) {
        dimensions_.erase(dimensions_.begin() + static_cast<std::ptrdiff_t>(index));
    }
}

void ConfigStore::setExemptPermissionLevel(int level) {
    if (level < 0) {
        level = 0;
    }
    if (level > 4) {
        level = 4;
    }
    exemptPermissionLevel_ = level;
}

bool ConfigStore::validate(std::string& error) const {
    std::set<std::string> ids;
    for (size_t index = 0; index < dimensions_.size(); ++index) {
        const std::string id = dimensions_[index].id();
        if (!isValidId(id)) {
            error = "dimensions[" + std::to_string(index) + "] 的 ID 非法：" + id;
            return false;
        }
        if (!ids.insert(id).second) {
            error = "重复维度 ID：" + id;
            return false;
        }
    }
    return true;
}

bool ConfigStore::isValidId(const std::string& id) {
    static const std::regex pattern(R"(^[a-z0-9_.-]+:[a-z0-9_./-]+$)");
    if (!std::regex_match(id, pattern)) {
        return false;
    }
    return id.find("..") == std::string::npos;
}

bool ConfigStore::readJson(const std::filesystem::path& file, json& out, std::string& error) {
    std::ifstream input(file, std::ios::binary);
    if (!input) {
        error = "无法打开文件";
        return false;
    }
    try {
        out = json::parse(input);
        return true;
    } catch (const std::exception& exception) {
        error = exception.what();
        return false;
    }
}

bool ConfigStore::writeJson(const std::filesystem::path& file, const json& value, std::string& error) {
    std::error_code fsError;
    const std::filesystem::path target = std::filesystem::absolute(file).lexically_normal();
    if (target.has_parent_path()) {
        std::filesystem::create_directories(target.parent_path(), fsError);
        if (fsError) {
            error = fsError.message();
            return false;
        }
    }

    std::filesystem::path temp = target;
    temp += L".tmp";
    {
        std::ofstream output(temp, std::ios::binary | std::ios::trunc);
        if (!output) {
            error = "无法创建临时文件";
            return false;
        }
        output << value.dump(2) << '\n';
        output.flush();
        if (!output) {
            error = "写入临时文件失败";
            return false;
        }
    }

    if (!MoveFileExW(
            temp.c_str(),
            target.c_str(),
            MOVEFILE_REPLACE_EXISTING | MOVEFILE_WRITE_THROUGH
    )) {
        error = "替换文件失败，错误码 " + std::to_string(GetLastError());
        std::filesystem::remove(temp, fsError);
        return false;
    }
    return true;
}

std::string ConfigStore::stringValue(const json& object, const char* key, const std::string& fallback) {
    if (!object.is_object()) {
        return fallback;
    }
    const auto it = object.find(key);
    if (it == object.end() || !it->is_string()) {
        return fallback;
    }
    return it->get<std::string>();
}

bool ConfigStore::boolValue(const json& object, const char* key, bool fallback) {
    if (!object.is_object()) {
        return fallback;
    }
    const auto it = object.find(key);
    if (it == object.end() || !it->is_boolean()) {
        return fallback;
    }
    return it->get<bool>();
}

std::vector<std::string> collectModIds(const ServerEnvironment& environment) {
    std::set<std::string> ids;
    for (const ModEntry& mod : environment.mods) {
        if (!mod.id.empty()) {
            ids.insert(mod.id);
        }
    }
    const auto addNamespaces = [&ids](const std::vector<std::string>& values) {
        for (const std::string& value : values) {
            const auto separator = value.find(':');
            if (separator == std::string::npos || separator == 0) {
                continue;
            }
            ids.insert(value.substr(0, separator));
        }
    };
    addNamespaces(environment.items);
    addNamespaces(environment.blocks);
    addNamespaces(environment.entities);
    addNamespaces(environment.structures);
    addNamespaces(environment.features);
    addNamespaces(environment.biomes);
    return std::vector<std::string>(ids.begin(), ids.end());
}

std::vector<std::string> ConfigStore::stringArray(const json& object, const char* key) {
    std::vector<std::string> values;
    if (!object.is_object()) {
        return values;
    }
    const auto it = object.find(key);
    if (it == object.end() || !it->is_array()) {
        return values;
    }
    for (const auto& value : *it) {
        if (value.is_string()) {
            values.push_back(value.get<std::string>());
        }
    }
    return values;
}

} // namespace dmui
