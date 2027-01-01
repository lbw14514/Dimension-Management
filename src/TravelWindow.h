#pragma once

#include <windows.h>

#include "ConfigStore.h"

namespace dmui {

class TravelWindow {
public:
    static bool edit(HWND parent, ConfigStore::json& travel);

private:
    TravelWindow(HWND parent, ConfigStore::json& travel);

    bool run();
    static LRESULT CALLBACK windowProc(HWND hwnd, UINT message, WPARAM wparam, LPARAM lparam);
    LRESULT handleMessage(UINT message, WPARAM wparam, LPARAM lparam);
    void createControls();
    void layoutControls();
    void loadValues();
    void applyValues();
    void complete(bool accepted);

    HWND parent_ = nullptr;
    HWND hwnd_ = nullptr;
    ConfigStore::json& result_;
    ConfigStore::json original_;
    HFONT font_ = nullptr;
    bool running_ = false;
    bool accepted_ = false;

    HWND titleLabel_ = nullptr;
    HWND hintText_ = nullptr;
    HWND allowOutgoingCheck_ = nullptr;
    HWND allowIncomingCheck_ = nullptr;
    HWND otherModsCheck_ = nullptr;
    HWND waystonesCheck_ = nullptr;
    HWND okButton_ = nullptr;
    HWND cancelButton_ = nullptr;
};

} // namespace dmui
