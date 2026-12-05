#pragma once

#include <windows.h>

#include <map>
#include <string>
#include <vector>

#include "ConfigStore.h"

namespace dmui {

class RulesWindow {
public:
    static bool edit(HWND parent, const ServerEnvironment& environment, ConfigStore::json& rules);

private:
    RulesWindow(HWND parent, const ServerEnvironment& environment, ConfigStore::json& rules);

    bool run();
    static LRESULT CALLBACK windowProc(HWND hwnd, UINT message, WPARAM wparam, LPARAM lparam);
    LRESULT handleMessage(UINT message, WPARAM wparam, LPARAM lparam);
    void createControls();
    void layoutControls();
    void loadValues();
    bool applyValues();
    void refreshGameruleList();
    void onGameruleSelected();
    void onRowSelected();
    void onAddGamerule();
    void onDeleteGamerule();
    void complete(bool accepted);

    HWND parent_ = nullptr;
    HWND hwnd_ = nullptr;
    const ServerEnvironment& environment_;
    ConfigStore::json& result_;
    ConfigStore::json original_;
    std::map<std::string, std::string> gameruleValues_;
    std::vector<std::string> gameruleOrder_;
    HFONT font_ = nullptr;
    bool running_ = false;
    bool accepted_ = false;

    HWND difficultyLabel_ = nullptr;
    HWND difficultyCombo_ = nullptr;
    HWND gameModeLabel_ = nullptr;
    HWND gameModeCombo_ = nullptr;
    HWND spawnHint_ = nullptr;
    HWND monstersCheck_ = nullptr;
    HWND animalsCheck_ = nullptr;
    HWND patrolsCheck_ = nullptr;
    HWND phantomsCheck_ = nullptr;
    HWND traderCheck_ = nullptr;
    HWND timeLabel_ = nullptr;
    HWND timeCombo_ = nullptr;
    HWND timeEdit_ = nullptr;
    HWND weatherLabel_ = nullptr;
    HWND weatherCombo_ = nullptr;
    HWND cleanupLabel_ = nullptr;
    HWND cleanupCombo_ = nullptr;
    HWND gameruleLabel_ = nullptr;
    HWND gameruleList_ = nullptr;
    HWND gameruleCombo_ = nullptr;
    HWND gameruleValueEdit_ = nullptr;
    HWND addGameruleButton_ = nullptr;
    HWND deleteGameruleButton_ = nullptr;
    HWND gameruleHint_ = nullptr;
    HWND okButton_ = nullptr;
    HWND cancelButton_ = nullptr;
};

} // namespace dmui
