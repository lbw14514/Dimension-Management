#pragma once

#include <windows.h>

#include "ConfigStore.h"

namespace dmui {

class PlayerScanWindow {
public:
    static bool edit(HWND parent, ConfigStore& store);

private:
    PlayerScanWindow(HWND parent, ConfigStore& store);

    bool run();
    static LRESULT CALLBACK windowProc(HWND hwnd, UINT message, WPARAM wparam, LPARAM lparam);
    LRESULT handleMessage(UINT message, WPARAM wparam, LPARAM lparam);
    void createControls();
    void layoutControls();
    void loadValue();
    void applyValue();
    void complete(bool accepted);

    HWND parent_ = nullptr;
    HWND hwnd_ = nullptr;
    ConfigStore& store_;
    HFONT font_ = nullptr;
    bool running_ = false;
    bool accepted_ = false;

    HWND titleLabel_ = nullptr;
    HWND levelLabel_ = nullptr;
    HWND levelCombo_ = nullptr;
    HWND hintText_ = nullptr;
    HWND okButton_ = nullptr;
    HWND cancelButton_ = nullptr;
};

} // namespace dmui
