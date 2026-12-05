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
    void chooseRootFolder();
    void loadSettings();
    void saveSettings();
    void loadStore();
    void populateList();
    void updateDetail();
    bool commitDetail();
    void selectById(const std::string& id);
    void onSave();
    void onReload();
    void onNewDimension();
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
    HWND idValue_ = nullptr;
    HWND fileLabel_ = nullptr;
    HWND fileValue_ = nullptr;
    HWND enabledCheck_ = nullptr;
    HWND structuresCheck_ = nullptr;
    HWND seedLabel_ = nullptr;
    HWND seedEdit_ = nullptr;
    HWND typeLabel_ = nullptr;
    HWND typeEdit_ = nullptr;
    HWND generatorLabel_ = nullptr;
    HWND generatorEdit_ = nullptr;
    HWND biomeLabel_ = nullptr;
    HWND biomeEdit_ = nullptr;
    HWND newButton_ = nullptr;
    HWND statusText_ = nullptr;

    HFONT font_ = nullptr;
    std::unique_ptr<ConfigStore> store_;
    std::filesystem::path settingsFile_;

    int currentIndex_ = -1;
    bool updatingUi_ = false;
    bool dirty_ = false;
    bool statusError_ = false;
    bool currentHasGeneratorSettings_ = false;
    bool currentHasBiomePreset_ = false;
};

} // namespace dmui
