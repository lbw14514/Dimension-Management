#pragma once

#include <windows.h>

#include <map>
#include <set>
#include <string>
#include <vector>

#include "ConfigStore.h"

namespace dmui {

class ContentWindow {
public:
    static bool edit(HWND parent, const ServerEnvironment& environment, ConfigStore::json& content);

private:
    ContentWindow(HWND parent, const ServerEnvironment& environment, ConfigStore::json& content);

    bool run();
    static LRESULT CALLBACK windowProc(HWND hwnd, UINT message, WPARAM wparam, LPARAM lparam);
    LRESULT handleMessage(UINT message, WPARAM wparam, LPARAM lparam);
    void createControls();
    void layoutControls();
    void loadFromJson();
    void rebuildList();
    void refreshRuleColumn(int row);
    void refreshCount();
    void onCategoryChanged();
    void onDefaultChanged();
    void onItemChanged(int row);
    void setAll(bool checked);
    void complete(bool accepted);

    std::string defaultRule() const;
    std::string oppositeRule() const;
    std::string currentCategory() const;
    std::vector<std::string> catalog() const;
    bool checkedFor(const std::string& id) const;
    void setRule(const std::string& id, bool checked);
    ConfigStore::json& categoryJson();
    static const wchar_t* categoryLabel(const std::string& key);
    static std::string categoryKey(int index);
    static int categoryIndex(const std::string& key);

    HWND parent_ = nullptr;
    HWND hwnd_ = nullptr;
    const ServerEnvironment& environment_;
    ConfigStore::json& result_;
    ConfigStore::json content_;
    std::vector<std::string> visible_;
    std::string category_ = "mods";
    HFONT font_ = nullptr;
    bool running_ = false;
    bool accepted_ = false;
    bool updating_ = false;

    HWND defaultLabel_ = nullptr;
    HWND defaultCombo_ = nullptr;
    HWND unknownLabel_ = nullptr;
    HWND unknownCombo_ = nullptr;
    HWND categoryLabel_ = nullptr;
    HWND categoryCombo_ = nullptr;
    HWND searchLabel_ = nullptr;
    HWND searchEdit_ = nullptr;
    HWND listView_ = nullptr;
    HWND hintText_ = nullptr;
    HWND countText_ = nullptr;
    HWND allButton_ = nullptr;
    HWND noneButton_ = nullptr;
    HWND okButton_ = nullptr;
    HWND cancelButton_ = nullptr;
};

} // namespace dmui
