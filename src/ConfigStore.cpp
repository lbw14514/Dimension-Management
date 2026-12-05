#include "ConfigStore.h"

#include <windows.h>

#include <algorithm>
#include <fstream>
#include <regex>
#include <set>
#include <sstream>

namespace dmui {
namespace {

std::string pathText(const std::filesystem::path& path) {
    return path.u8string().empty()
            ? std::string()
            : std::string(reinterpret_cast<const char*>(path.u8string().c_str()));
}

bool hasForbiddenPath(const std::filesystem::path& path) {
    if (path.is_absolute()) {
        return true;
    }
    for (const auto& part : path) {
        const std::string text = part.string();
        if (text == ".." || text == ".") {
            return true;
        }
    }
    return false;
}

} // namespace

ConfigStore::ConfigStore(std::filesystem::path root)
        : root_(std::move(root)),
          worldgenFile_(root_ / "worldgen.json") {
}

bool ConfigStore::load() {
    lastError_.clear();
    dimensions_.clear();
    worldgen_ = json::object();

    std::error_code error;
    if (!std::filesystem::exists(root_, error) || !std::filesystem::is_directory(root_, error)) {
        lastError_ = "配置目录不存在：" + pathText(root_);
        return false;
    }

    loadWorldgen();
    loadDimensions();
    refreshStructures();

    std::sort(dimensions_.begin(), dimensions_.end(), [](const DimensionEntry& left, const DimensionEntry& right) {
        return left.id < right.id;
    });
    return true;
}

bool ConfigStore::save() {
    lastError_.clear();

    for (auto& entry : dimensions_) {
        if (entry.file.empty()) {
            continue;
        }
        entry.config["id"] = entry.id;
        std::string error;
        if (!writeJson(entry.file, entry.config, error)) {
            lastError_ = "写入 " + pathText(entry.file) + " 失败：" + error;
            return false;
        }
    }

    if (!worldgen_.is_object()) {
        worldgen_ = json::object();
    }
    if (!worldgen_.contains("schema_version")) {
        worldgen_["schema_version"] = 1;
    }
    if (!worldgen_.contains("dimensions") || !worldgen_["dimensions"].is_object()) {
        worldgen_["dimensions"] = json::object();
    }
    auto& worldgenDimensions = worldgen_["dimensions"];
    for (const auto& entry : dimensions_) {
        worldgenDimensions[entry.id]["structures"] = entry.structures;
    }

    const bool hadWorldgen = std::filesystem::exists(worldgenFile_);
    if (hadWorldgen || !dimensions_.empty()) {
        std::string error;
        if (!writeJson(worldgenFile_, worldgen_, error)) {
            lastError_ = "写入 " + pathText(worldgenFile_) + " 失败：" + error;
            return false;
        }
    }
    return true;
}

bool ConfigStore::setStructures(const std::string& id, bool enabled) {
    for (auto& entry : dimensions_) {
        if (entry.id == id) {
            entry.structures = enabled;
            return true;
        }
    }
    return false;
}

bool ConfigStore::addDimension(const std::string& id, std::string& error) {
    error.clear();
    if (!isValidId(id)) {
        error = "维度 ID 必须是小写 namespace:path，不能包含 ..";
        return false;
    }
    for (const auto& entry : dimensions_) {
        if (entry.id == id) {
            error = "维度已经存在：" + id;
            return false;
        }
    }

    const auto split = id.find(':');
    const std::string namespacePart = id.substr(0, split);
    const std::string pathPart = id.substr(split + 1);
    std::filesystem::path relative = std::filesystem::path(namespacePart) / std::filesystem::path(pathPart + ".json");
    if (hasForbiddenPath(relative)) {
        error = "维度 ID 路径不安全";
        return false;
    }
    const std::filesystem::path file = root_ / "dimensions" / relative;
    if (std::filesystem::exists(file)) {
        error = "配置文件已经存在：" + pathText(file);
        return false;
    }

    json config = json::object();
    config["id"] = id;
    config["enabled"] = true;
    config["source"] = "managed";
    config["override"] = false;

    json dimensionType = json::object();
    dimensionType["mode"] = "existing";
    dimensionType["id"] = "minecraft:overworld";
    config["dimension_type"] = dimensionType;

    json biomeSource = json::object();
    biomeSource["type"] = "minecraft:multi_noise";
    biomeSource["preset"] = "minecraft:overworld";

    json generator = json::object();
    generator["type"] = "minecraft:noise";
    generator["settings"] = "minecraft:overworld";
    generator["biome_source"] = biomeSource;
    config["generator"] = generator;

    config["seed"] = nullptr;
    config["rules"] = json::object();
    config["content"] = json::object();
    config["isolation"] = json::object();
    config["travel"] = json::object();

    std::string writeError;
    if (!writeJson(file, config, writeError)) {
        error = "写入 " + pathText(file) + " 失败：" + writeError;
        return false;
    }

    DimensionEntry entry;
    entry.id = id;
    entry.file = file;
    entry.config = std::move(config);
    entry.structures = true;
    dimensions_.push_back(std::move(entry));
    std::sort(dimensions_.begin(), dimensions_.end(), [](const DimensionEntry& left, const DimensionEntry& right) {
        return left.id < right.id;
    });
    return true;
}

std::string ConfigStore::nextDimensionId() const {
    for (int index = 1; index < 10000; ++index) {
        const std::string id = "dimensionmanagement:new_dimension_" + std::to_string(index);
        bool exists = false;
        for (const auto& entry : dimensions_) {
            if (entry.id == id) {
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

bool ConfigStore::isValidId(const std::string& id) {
    static const std::regex pattern(R"(^[a-z0-9_.-]+:[a-z0-9_./-]+$)");
    if (!std::regex_match(id, pattern)) {
        return false;
    }
    return id.find("..") == std::string::npos;
}

void ConfigStore::loadWorldgen() {
    worldgen_ = json::object();
    std::error_code error;
    if (!std::filesystem::is_regular_file(worldgenFile_, error)) {
        return;
    }
    json parsed;
    std::string readError;
    if (!readJson(worldgenFile_, parsed, readError)) {
        lastError_ = "worldgen.json 读取失败：" + readError;
        return;
    }
    if (!parsed.is_object()) {
        lastError_ = "worldgen.json 根节点不是对象";
        return;
    }
    worldgen_ = std::move(parsed);
}

void ConfigStore::loadDimensions() {
    const std::filesystem::path dimensionsDir = root_ / "dimensions";
    std::error_code error;
    if (!std::filesystem::is_directory(dimensionsDir, error)) {
        return;
    }

    std::set<std::string> seen;
    std::ostringstream warnings;
    for (const auto& item : std::filesystem::recursive_directory_iterator(
            dimensionsDir,
            std::filesystem::directory_options::skip_permission_denied,
            error
    )) {
        if (error) {
            break;
        }
        if (!item.is_regular_file(error) || item.path().extension() != ".json") {
            continue;
        }

        json config;
        std::string readError;
        if (!readJson(item.path(), config, readError)) {
            warnings << pathText(item.path()) << " 读取失败：" << readError << '\n';
            continue;
        }
        if (!config.is_object()) {
            warnings << pathText(item.path()) << " 不是对象\n";
            continue;
        }
        const auto idIt = config.find("id");
        if (idIt == config.end() || !idIt->is_string() || idIt->get<std::string>().empty()) {
            warnings << pathText(item.path()) << " 缺少 id\n";
            continue;
        }
        const std::string id = idIt->get<std::string>();
        if (!seen.insert(id).second) {
            warnings << "重复维度 ID：" << id << '\n';
            continue;
        }

        DimensionEntry entry;
        entry.id = id;
        entry.file = item.path();
        entry.config = std::move(config);
        dimensions_.push_back(std::move(entry));
    }

    if (!warnings.str().empty()) {
        lastError_ = warnings.str();
        while (!lastError_.empty() && lastError_.back() == '\n') {
            lastError_.pop_back();
        }
    }
}

void ConfigStore::refreshStructures() {
    bool worldgenDimensionsValid = false;
    auto worldgenIt = worldgen_.find("dimensions");
    if (worldgenIt != worldgen_.end() && worldgenIt->is_object()) {
        worldgenDimensionsValid = true;
        for (auto& entry : dimensions_) {
            auto configIt = worldgenIt->find(entry.id);
            if (configIt != worldgenIt->end() && configIt->is_object()) {
                auto structuresIt = configIt->find("structures");
                if (structuresIt != configIt->end() && structuresIt->is_boolean()) {
                    entry.structures = structuresIt->get<bool>();
                }
            }
        }
    } else if (worldgenIt != worldgen_.end()) {
        worldgen_["dimensions"] = json::object();
    }

    if (!worldgenDimensionsValid) {
        return;
    }

    std::set<std::string> loaded;
    for (const auto& entry : dimensions_) {
        loaded.insert(entry.id);
    }
    for (auto& [id, value] : worldgenIt->items()) {
        if (loaded.count(id) != 0 || !value.is_object()) {
            continue;
        }
        DimensionEntry entry;
        entry.id = id;
        entry.structures = true;
        auto structuresIt = value.find("structures");
        if (structuresIt != value.end() && structuresIt->is_boolean()) {
            entry.structures = structuresIt->get<bool>();
        }
        entry.config = json::object();
        entry.config["id"] = id;
        dimensions_.push_back(std::move(entry));
    }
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
    if (file.has_parent_path()) {
        std::filesystem::create_directories(file.parent_path(), fsError);
        if (fsError) {
            error = fsError.message();
            return false;
        }
    }

    std::filesystem::path temp = file;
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
            file.c_str(),
            MOVEFILE_REPLACE_EXISTING | MOVEFILE_WRITE_THROUGH
    )) {
        error = "替换文件失败，错误码 " + std::to_string(GetLastError());
        std::filesystem::remove(temp, fsError);
        return false;
    }
    return true;
}

} // namespace dmui
