#pragma once

#include <filesystem>
#include <string>
#include <vector>

#include <nlohmann/json.hpp>

namespace dmui {

struct DimensionEntry {
    std::string id;
    std::filesystem::path file;
    nlohmann::ordered_json config;
    bool structures = true;
};

class ConfigStore {
public:
    using json = nlohmann::ordered_json;

    explicit ConfigStore(std::filesystem::path root);

    bool load();
    bool save();

    const std::filesystem::path& root() const { return root_; }
    const std::string& lastError() const { return lastError_; }

    std::vector<DimensionEntry>& dimensions() { return dimensions_; }
    const std::vector<DimensionEntry>& dimensions() const { return dimensions_; }

    bool setStructures(const std::string& id, bool enabled);
    bool addDimension(const std::string& id, std::string& error);
    std::string nextDimensionId() const;

    static bool isValidId(const std::string& id);

private:
    std::filesystem::path root_;
    std::filesystem::path worldgenFile_;
    json worldgen_;
    std::vector<DimensionEntry> dimensions_;
    std::string lastError_;

    void loadDimensions();
    void loadWorldgen();
    void refreshStructures();
    static bool readJson(const std::filesystem::path& file, json& out, std::string& error);
    static bool writeJson(const std::filesystem::path& file, const json& value, std::string& error);
};

} // namespace dmui
