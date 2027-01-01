#include <windows.h>

#include <algorithm>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <sstream>
#include <string>

#include "ConfigStore.h"

namespace {

int failures = 0;

void expect(bool condition, const std::string& message) {
    if (!condition) {
        std::cerr << "FAIL: " << message << '\n';
        ++failures;
    }
}

void writeFile(const std::filesystem::path& file, const std::string& text) {
    std::filesystem::create_directories(file.parent_path());
    std::ofstream output(file, std::ios::binary | std::ios::trunc);
    output << text;
}

const dmui::DimensionEntry* find(const dmui::ConfigStore& store, const std::string& id) {
    for (const auto& entry : store.dimensions()) {
        if (entry.id() == id) {
            return &entry;
        }
    }
    return nullptr;
}

int findIndex(const dmui::ConfigStore& store, const std::string& id) {
    const auto& dimensions = store.dimensions();
    for (size_t index = 0; index < dimensions.size(); ++index) {
        if (dimensions[index].id() == id) {
            return static_cast<int>(index);
        }
    }
    return -1;
}

const char* kProfile = R"({
  "schema_version": 2,
  "generated_by": "dimensionmanagement",
  "server": {
    "minecraft_version": "26.1.2",
    "neoforge_version": "26.1.2.130",
    "mods": [ { "id": "minecraft", "name": "Minecraft", "version": "26.1.2" } ],
    "dimension_types": [ "minecraft:overworld", "minecraft:the_nether" ],
    "noise_settings": [ "minecraft:amplified", "minecraft:overworld" ],
    "biome_presets": [ "minecraft:overworld" ],
    "world_presets": [ "minecraft:normal" ],
    "items": [ "minecraft:stone", "minecraft:diamond" ],
    "blocks": [ "minecraft:stone" ],
    "entities": [ "minecraft:pig" ],
    "structures": [ "minecraft:village" ],
    "features": [ "minecraft:trees" ],
    "biomes": [ "minecraft:plains" ],
    "existing_dimensions": [
      { "id": "minecraft:overworld", "dimension_type": "minecraft:overworld", "loaded": true }
    ],
    "gamerules": [
      { "id": "minecraft:keep_inventory", "type": "bool" },
      { "id": "minecraft:random_tick_speed", "type": "int" }
    ]
  },
  "defaults": { "content": { "default": "deny" } },
  "player_scan": { "exempt_permission_level": 3 },
  "dimensions": [
    {
      "id": "dimensionmanagement:sky",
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
      "seed": "123",
      "rules": {},
      "content": { "default": "deny" },
      "isolation": {},
      "travel": {
        "allow_outgoing": false,
        "allow_incoming": true,
        "other_mods": false,
        "waystones": true
      }
    },
    {
      "id": "minecraft:overworld",
      "source": "existing",
      "structures": true
    }
  ]
})";

} // namespace

int main() {
    const std::filesystem::path root = std::filesystem::temp_directory_path()
            / ("dmui-test-" + std::to_string(GetCurrentProcessId()));
    std::filesystem::remove_all(root);
    const std::filesystem::path profile = root / "runtime-dimensions.json";
    writeFile(profile, kProfile);

    {
        dmui::ConfigStore store(profile);
        expect(store.load(), "load profile");

        const auto& environment = store.environment();
        expect(environment.minecraftVersion == "26.1.2", "reads minecraft version");
        expect(environment.mods.size() == 1, "reads mod list");
        expect(environment.dimensionTypes.size() == 2, "reads dimension types");
        expect(environment.noiseSettings.size() == 2, "reads noise settings");
        expect(environment.biomePresets.size() == 1, "reads biome presets");
        expect(environment.worldPresets.size() == 1, "reads world presets");
        expect(environment.worldPresets[0] == "minecraft:normal", "reads world preset id");
        expect(environment.items.size() == 2, "reads item catalog");
        expect(environment.blocks.size() == 1, "reads block catalog");
        expect(environment.entities.size() == 1, "reads entity catalog");
        expect(environment.structures.size() == 1, "reads structure catalog");
        expect(environment.features.size() == 1, "reads feature catalog");
        expect(environment.biomes.size() == 1, "reads biome catalog");
        expect(environment.existingDimensions.size() == 1, "reads existing dimensions");
        expect(environment.gamerules.size() == 2, "reads gamerules");
        expect(environment.gamerules[0].id == "minecraft:keep_inventory", "reads gamerule id");
        expect(environment.gamerules[0].type == "bool", "reads gamerule type");

        expect(store.dimensions().size() == 2, "reads two dimensions");
        const auto* sky = find(store, "dimensionmanagement:sky");
        expect(sky != nullptr, "finds managed dimension");
        expect(sky != nullptr && !sky->structures, "reads structures=false");
        expect(sky != nullptr && sky->source() == "managed", "reads source");
        expect(sky != nullptr && sky->typeMode() == "existing", "reads type mode");
        expect(sky != nullptr && sky->typeValue() == "minecraft:overworld", "reads type id");
        expect(sky != nullptr && sky->worldPreset() == "minecraft:normal", "reads world preset");
        expect(sky != nullptr && sky->seed() == "123", "reads seed");
        expect(sky != nullptr && sky->config["travel"]["allow_outgoing"] == false,
               "reads travel allow_outgoing");
        expect(sky != nullptr && sky->config["travel"]["allow_incoming"] == true,
               "reads travel allow_incoming");
        expect(sky != nullptr && sky->config["travel"]["other_mods"] == false,
               "reads travel other_mods");
        expect(sky != nullptr && sky->config["travel"]["waystones"] == true,
               "reads travel waystones");
        expect(store.exemptPermissionLevel() == 3, "reads exempt permission level");
        store.setExemptPermissionLevel(4);

        const auto* overworld = find(store, "minecraft:overworld");
        expect(overworld != nullptr && overworld->source() == "existing", "reads existing source");
        expect(overworld != nullptr && overworld->structures, "reads existing structures");

        const int skyIndex = findIndex(store, "dimensionmanagement:sky");
        expect(skyIndex >= 0, "finds sky index");
        store.dimensions()[static_cast<size_t>(skyIndex)].structures = true;

        std::string error;
        expect(
                store.addDimension("dimensionmanagement:new_test", error),
                "adds new dimension"
        );
        expect(store.dimensions().size() == 3, "keeps three dimensions");
        const auto* added = find(store, "dimensionmanagement:new_test");
        expect(added != nullptr && added->source() == "managed", "new dimension is managed");
        expect(added != nullptr && added->worldPreset() == "minecraft:normal",
               "new dimension defaults to normal world preset");
        expect(added != nullptr && !added->hasGenerator(),
               "new dimension does not invent a generator");
        expect(added != nullptr && added->config.contains("travel") && added->config["travel"].is_object(),
               "new dimension has travel object");

        expect(!store.addDimension("Bad ID", error), "rejects invalid dimension id");
        expect(!store.addDimension("dimensionmanagement:sky", error), "rejects duplicate dimension");

        expect(store.save(), "saves profile");
    }

    {
        dmui::ConfigStore store(profile);
        expect(store.load(), "reload profile");
        expect(store.dimensions().size() == 3, "keeps saved dimensions");
        expect(store.exemptPermissionLevel() == 4, "keeps exempt permission level");
        const auto* sky = find(store, "dimensionmanagement:sky");
        expect(sky != nullptr && sky->structures, "keeps structures=true");
        expect(sky != nullptr && sky->config["travel"]["allow_outgoing"] == false,
               "keeps travel allow_outgoing");
        expect(sky != nullptr && sky->config["travel"]["other_mods"] == false,
               "keeps travel other_mods");
        expect(find(store, "dimensionmanagement:new_test") != nullptr, "keeps added dimension");

        const int index = findIndex(store, "dimensionmanagement:new_test");
        expect(index >= 0, "finds added index");
        store.removeDimension(static_cast<size_t>(index));
        expect(store.dimensions().size() == 2, "removes dimension");
        expect(store.save(), "saves after remove");
    }

    {
        dmui::ConfigStore store(profile);
        expect(store.load(), "reload after remove");
        expect(store.dimensions().size() == 2, "keeps removed state");
        expect(store.environment().mods.size() == 1, "keeps server environment");
    }

    {
        const std::filesystem::path noScan = root / "no-scan.json";
        writeFile(noScan, R"({ "schema_version": 2, "dimensions": [] })");
        dmui::ConfigStore store(noScan);
        expect(store.load(), "loads profile without player_scan");
        expect(store.exemptPermissionLevel() == 0, "defaults exempt permission to 0");
    }

    {
        const std::filesystem::path badVersion = root / "bad-version.json";
        writeFile(badVersion, R"({ "schema_version": 1, "dimensions": [] })");
        dmui::ConfigStore store(badVersion);
        expect(!store.load(), "rejects schema version 1");
    }

    {
        const std::filesystem::path missing = root / "missing.json";
        dmui::ConfigStore store(missing);
        expect(!store.load(), "rejects missing file");
    }

    {
        std::ostringstream json;
        json << "{ \"schema_version\": 2, \"server\": { \"mods\": [";
        for (int i = 0; i < 100; ++i) {
            if (i > 0) {
                json << ",";
            }
            json << "{ \"id\": \"mod" << i << "\", \"name\": \"Mod" << i
                 << "\", \"version\": \"1.0\" }";
        }
        json << "], \"items\": [\"hiddenmod:item\", \"mod5:item\"] }, \"dimensions\": [] }";
        const std::filesystem::path many = root / "many-mods.json";
        writeFile(many, json.str());

        dmui::ConfigStore store(many);
        expect(store.load(), "loads profile with 100 mods");
        expect(store.environment().mods.size() == 100, "reads all 100 mods");
        const std::vector<std::string> ids = dmui::collectModIds(store.environment());
        expect(
                std::find(ids.begin(), ids.end(), "mod99") != ids.end(),
                "keeps mods beyond 80"
        );
        expect(
                std::find(ids.begin(), ids.end(), "hiddenmod") != ids.end(),
                "adds namespace from item ids"
        );
    }

    expect(dmui::ConfigStore::isValidId("dimensionmanagement:sky"), "accepts valid id");
    expect(!dmui::ConfigStore::isValidId("Bad ID"), "rejects invalid id");

    std::filesystem::remove_all(root);
    if (failures == 0) {
        std::cout << "OK\n";
        return 0;
    }
    std::cerr << failures << " failure(s)\n";
    return 1;
}
