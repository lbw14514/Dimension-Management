#include <windows.h>

#include <filesystem>
#include <fstream>
#include <iostream>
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
        if (entry.id == id) {
            return &entry;
        }
    }
    return nullptr;
}

} // namespace

int main() {
    const std::filesystem::path root = std::filesystem::temp_directory_path()
            / ("dmui-test-" + std::to_string(GetCurrentProcessId()));
    std::filesystem::remove_all(root);

    writeFile(
            root / "dimensions" / "dimensionmanagement" / "sky_test.json",
            R"({
  "id": "dimensionmanagement:sky_test",
  "enabled": true,
  "source": "managed",
  "dimension_type": { "mode": "existing", "id": "minecraft:overworld" },
  "generator": {
    "type": "minecraft:noise",
    "settings": "minecraft:overworld",
    "biome_source": { "type": "minecraft:multi_noise", "preset": "minecraft:overworld" }
  },
  "seed": null
})"
    );
    writeFile(
            root / "worldgen.json",
            R"({
  "schema_version": 1,
  "dimensions": {
    "dimensionmanagement:sky_test": { "structures": false },
    "minecraft:overworld": { "structures": true }
  }
})"
    );

    {
        dmui::ConfigStore store(root);
        expect(store.load(), "load sample config");
        expect(store.dimensions().size() == 2, "loads dimension file and worldgen entry");

        const auto* sky = find(store, "dimensionmanagement:sky_test");
        expect(sky != nullptr, "finds sky_test");
        expect(sky != nullptr && !sky->structures, "reads structures=false");
        expect(sky != nullptr && !sky->file.empty(), "dimension file path exists");

        const auto* overworld = find(store, "minecraft:overworld");
        expect(overworld != nullptr, "finds worldgen-only overworld");
        expect(overworld != nullptr && overworld->file.empty(), "worldgen-only entry has no file");
        expect(overworld != nullptr && overworld->structures, "reads structures=true");

        expect(store.setStructures("dimensionmanagement:sky_test", true), "sets sky_test structures");
        expect(store.setStructures("minecraft:overworld", false), "sets overworld structures");
        expect(store.save(), "saves changes");
    }

    {
        dmui::ConfigStore store(root);
        expect(store.load(), "reload after save");
        const auto* sky = find(store, "dimensionmanagement:sky_test");
        const auto* overworld = find(store, "minecraft:overworld");
        expect(sky != nullptr && sky->structures, "keeps sky_test structures=true");
        expect(overworld != nullptr && !overworld->structures, "keeps overworld structures=false");
    }

    {
        dmui::ConfigStore store(root);
        expect(store.load(), "reload before add");
        std::string error;
        expect(
                store.addDimension("dimensionmanagement:new_test", error),
                "adds new dimension template"
        );
        expect(
                std::filesystem::is_regular_file(
                        root / "dimensions" / "dimensionmanagement" / "new_test.json"
                ),
                "writes new dimension file"
        );
        expect(store.save(), "saves new dimension");
    }

    {
        dmui::ConfigStore store(root);
        expect(store.load(), "reload after add");
        expect(store.dimensions().size() == 3, "keeps three dimensions");
        expect(find(store, "dimensionmanagement:new_test") != nullptr, "finds new dimension");

        std::string error;
        expect(!store.addDimension("Bad ID", error), "rejects invalid dimension id");
        expect(!store.addDimension("dimensionmanagement:sky_test", error), "rejects duplicate dimension");
    }

    std::filesystem::remove_all(root);
    if (failures == 0) {
        std::cout << "OK\n";
        return 0;
    }
    std::cerr << failures << " failure(s)\n";
    return 1;
}
