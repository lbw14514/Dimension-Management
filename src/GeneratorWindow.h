#pragma once

#include <windows.h>

#include <string>
#include <vector>

#include "ConfigStore.h"

namespace dmui {

class GeneratorWindow {
public:
    static bool edit(HWND parent, const ServerEnvironment& environment, ConfigStore::json& generator);

private:
    struct Layer {
        std::string block;
        int height = 1;
    };

    GeneratorWindow(HWND parent, const ServerEnvironment& environment, ConfigStore::json& generator);

    bool run();
    static LRESULT CALLBACK windowProc(HWND hwnd, UINT message, WPARAM wparam, LPARAM lparam);
    LRESULT handleMessage(UINT message, WPARAM wparam, LPARAM lparam);
    void createControls();
    void layoutControls();
    void loadValues();
    bool applyValues();
    void refreshLayers();
    void onLayerSelected();
    void onAddLayer();
    void onDeleteLayer();
    void onTypeChanged();
    void updateGroupVisibility();
    void regenerateJson();
    bool parseJsonEditor(ConfigStore::json& out);
    std::string selectedType() const;
    void complete(bool accepted);

    HWND parent_ = nullptr;
    HWND hwnd_ = nullptr;
    const ServerEnvironment& environment_;
    ConfigStore::json& result_;
    ConfigStore::json original_;
    std::vector<Layer> layers_;
    HFONT font_ = nullptr;
    bool running_ = false;
    bool accepted_ = false;
    bool jsonDirty_ = false;
    bool updatingUi_ = false;

    HWND typeLabel_ = nullptr;
    HWND typeCombo_ = nullptr;
    HWND noiseSettingsLabel_ = nullptr;
    HWND noiseSettingsCombo_ = nullptr;
    HWND noiseBiomeLabel_ = nullptr;
    HWND noiseBiomeCombo_ = nullptr;
    HWND layerLabel_ = nullptr;
    HWND layerList_ = nullptr;
    HWND layerBlockLabel_ = nullptr;
    HWND layerBlockEdit_ = nullptr;
    HWND layerHeightLabel_ = nullptr;
    HWND layerHeightEdit_ = nullptr;
    HWND addLayerButton_ = nullptr;
    HWND deleteLayerButton_ = nullptr;
    HWND flatBiomeLabel_ = nullptr;
    HWND flatBiomeEdit_ = nullptr;
    HWND structuresCheck_ = nullptr;
    HWND lakesCheck_ = nullptr;
    HWND featuresCheck_ = nullptr;
    HWND debugHint_ = nullptr;
    HWND jsonLabel_ = nullptr;
    HWND jsonEdit_ = nullptr;
    HWND okButton_ = nullptr;
    HWND cancelButton_ = nullptr;
};

} // namespace dmui
