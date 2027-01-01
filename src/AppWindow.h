#pragma once

#include <windows.h>

#include <filesystem>
#include <memory>
#include <string>

#include "ConfigStore.h"

namespace dmui {

class AppWindow {
public:
    AppWindow() = default;
    ~AppWindow();

    bool create(HINSTANCE instance, int showCommand);
    int run();

private:
    static LRESULT CALLBACK windowProc(HWND hwnd, UINT message, WPARAM wparam, LPARAM lparam);
    LRESULT handleMessage(UINT message, WPARAM wparam, LPARAM lparam);

    void createControls();
    void layoutControls();
    void applyFont(HWND control);
    void chooseProfileFile();
    void loadSettings();
    void saveSettings();
    void loadStore();
    void populateList();
    void populateCombo(HWND combo, const std::vector<std::string>& values, const std::string& current);
    void refreshTypeCombo();
    void updateDetail();
    bool commitDetail();
    void selectById(const std::string& id);
    void onSave();
    void onReload();
    void onNewDimension();
    void onDeleteDimension();
    void onEditRules();
    void onEditGenerator();
    void onEditContent();
    void onEditTravel();
    void onEditPlayerScan();
    void applyWorldType();
    void applyDimensionType();
    void applyGameMode();
    void updateAdvancedVisibility();
    void showEnvironment();
    void updateTitle();
    void setStatus(const std::wstring& text, bool error = false);
    bool confirmDiscard();

    const DimensionEntry* currentEntry() const;
    DimensionEntry* currentEntry();

    HINSTANCE instance_ = nullptr;
    HWND hwnd_ = nullptr;

    HWND pathEdit_ = nullptr;
    HWND chooseButton_ = nullptr;
    HWND reloadButton_ = nullptr;
    HWND saveButton_ = nullptr;
    HWND listView_ = nullptr;

    HWND idLabel_ = nullptr;
    HWND idEdit_ = nullptr;
    HWND sourceLabel_ = nullptr;
    HWND sourceCombo_ = nullptr;
    HWND enabledCheck_ = nullptr;
    HWND structuresCheck_ = nullptr;
    HWND worldTypeLabel_ = nullptr;
    HWND worldTypeCombo_ = nullptr;
    HWND dimensionTypeLabel_ = nullptr;
    HWND dimensionTypeCombo_ = nullptr;
    HWND gameModeLabel_ = nullptr;
    HWND gameModeCombo_ = nullptr;
    HWND advancedCheck_ = nullptr;
    HWND seedLabel_ = nullptr;
    HWND seedEdit_ = nullptr;
    HWND typeModeLabel_ = nullptr;
    HWND typeModeCombo_ = nullptr;
    HWND typeLabel_ = nullptr;
    HWND typeCombo_ = nullptr;
    HWND worldPresetLabel_ = nullptr;
    HWND worldPresetCombo_ = nullptr;
    HWND generatorLabel_ = nullptr;
    HWND generatorCombo_ = nullptr;
    HWND generatorButton_ = nullptr;
    HWND biomeLabel_ = nullptr;
    HWND biomeCombo_ = nullptr;
    HWND newButton_ = nullptr;
    HWND deleteButton_ = nullptr;
    HWND environmentButton_ = nullptr;
    HWND rulesButton_ = nullptr;
    HWND contentButton_ = nullptr;
    HWND travelButton_ = nullptr;
    HWND scanButton_ = nullptr;
    HWND statusText_ = nullptr;

    HFONT font_ = nullptr;
    std::unique_ptr<ConfigStore> store_;
    std::filesystem::path settingsFile_;

    int currentIndex_ = -1;
    bool updatingUi_ = false;
    bool dirty_ = false;
    bool statusError_ = false;
    bool advancedVisible_ = false;
    bool worldTypeDirty_ = false;
};

} // namespace dmui
