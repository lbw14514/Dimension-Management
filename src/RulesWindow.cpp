#include "RulesWindow.h"

#include <windows.h>
#include <commctrl.h>

#include <algorithm>
#include <cctype>
#include <map>
#include <sstream>

#include "Utf8.h"

namespace dmui {
namespace {

constexpr wchar_t kWindowClass[] = L"DimensionRulesWindow";

enum ControlId : int {
    ID_OK = 2001,
    ID_CANCEL = 2002,
    ID_TIME_COMBO = 2003,
    ID_GAMERULE_COMBO = 2004,
    ID_ADD_RULE = 2005,
    ID_DELETE_RULE = 2006,
    ID_RULE_LIST = 2007,
};

using json = ConfigStore::json;

std::wstring getText(HWND control) {
    const int length = GetWindowTextLengthW(control);
    if (length <= 0) {
        return {};
    }
    std::wstring text(static_cast<size_t>(length) + 1, L'\0');
    const int copied = GetWindowTextW(control, text.data(), length + 1);
    text.resize(copied > 0 ? static_cast<size_t>(copied) : 0);
    return text;
}

void setText(HWND control, const std::wstring& text) {
    if (control != nullptr) {
        SetWindowTextW(control, text.c_str());
    }
}

std::wstring trim(std::wstring text) {
    const auto isSpace = [](wchar_t ch) {
        return ch == L' ' || ch == L'\t' || ch == L'\r' || ch == L'\n';
    };
    while (!text.empty() && isSpace(text.front())) {
        text.erase(text.begin());
    }
    while (!text.empty() && isSpace(text.back())) {
        text.pop_back();
    }
    return text;
}

std::string lower(std::string text) {
    std::transform(text.begin(), text.end(), text.begin(), [](unsigned char ch) {
        return static_cast<char>(std::tolower(ch));
    });
    return text;
}

bool isDropDownList(HWND combo) {
    return (GetWindowLongW(combo, GWL_STYLE) & 0x0003) == CBS_DROPDOWNLIST;
}

void selectCombo(HWND combo, const std::wstring& value) {
    int index = static_cast<int>(SendMessageW(
            combo,
            CB_FINDSTRINGEXACT,
            static_cast<WPARAM>(-1),
            reinterpret_cast<LPARAM>(value.c_str())
    ));
    if (index == CB_ERR) {
        index = SendMessageW(combo, CB_GETCOUNT, 0, 0) > 0 ? 0 : -1;
    }
    SendMessageW(combo, CB_SETCURSEL, static_cast<WPARAM>(index), 0);
}

void populateCombo(HWND combo, const std::vector<std::string>& values, const std::string& current) {
    SendMessageW(combo, CB_RESETCONTENT, 0, 0);
    for (const std::string& value : values) {
        const std::wstring wide = utf8ToWide(value);
        SendMessageW(combo, CB_ADDSTRING, 0, reinterpret_cast<LPARAM>(wide.c_str()));
    }
    if (isDropDownList(combo)) {
        selectCombo(combo, utf8ToWide(current));
    } else {
        setText(combo, utf8ToWide(current));
    }
}

std::string comboValue(HWND combo) {
    return wideToUtf8(trim(getText(combo)));
}

std::string valueString(const json& object, const char* key, const std::string& fallback) {
    if (!object.is_object()) {
        return fallback;
    }
    const auto it = object.find(key);
    if (it == object.end() || !it->is_string()) {
        return fallback;
    }
    return it->get<std::string>();
}

std::string ruleType(const ServerEnvironment& environment, const std::string& id) {
    for (const GameruleInfo& gamerule : environment.gamerules) {
        if (gamerule.id == id) {
            return gamerule.type;
        }
    }
    return {};
}

long timePreset(const std::string& mode) {
    if (mode == "day") {
        return 1000;
    }
    if (mode == "noon") {
        return 6000;
    }
    if (mode == "sunset") {
        return 12000;
    }
    if (mode == "night") {
        return 13000;
    }
    if (mode == "midnight") {
        return 18000;
    }
    return -1;
}

void setTriState(HWND check, const json* spawn, const char* key) {
    if (spawn == nullptr || !spawn->is_object()) {
        SendMessageW(check, BM_SETCHECK, BST_INDETERMINATE, 0);
        return;
    }
    const auto it = spawn->find(key);
    if (it == spawn->end() || !it->is_boolean()) {
        SendMessageW(check, BM_SETCHECK, BST_INDETERMINATE, 0);
        return;
    }
    SendMessageW(check, BM_SETCHECK, it->get<bool>() ? BST_CHECKED : BST_UNCHECKED, 0);
}

void addTriState(json& spawn, const char* key, HWND check) {
    const LRESULT state = SendMessageW(check, BM_GETCHECK, 0, 0);
    if (state == BST_INDETERMINATE) {
        return;
    }
    spawn[key] = (state == BST_CHECKED);
}

void setSubItem(HWND list, int row, int column, const std::wstring& text) {
    std::wstring copy = text;
    LVITEMW item{};
    item.iSubItem = column;
    item.pszText = copy.data();
    SendMessageW(list, LVM_SETITEMTEXTW, static_cast<WPARAM>(row), reinterpret_cast<LPARAM>(&item));
}

} // namespace

RulesWindow::RulesWindow(
        HWND parent,
        const ServerEnvironment& environment,
        ConfigStore::json& rules
) : parent_(parent),
    environment_(environment),
    result_(rules),
    original_(rules.is_object() ? rules : ConfigStore::json::object()) {
}

bool RulesWindow::edit(HWND parent, const ServerEnvironment& environment, ConfigStore::json& rules) {
    RulesWindow window(parent, environment, rules);
    return window.run();
}

bool RulesWindow::run() {
    HINSTANCE instance = GetModuleHandleW(nullptr);
    WNDCLASSEXW windowClass{};
    windowClass.cbSize = sizeof(windowClass);
    windowClass.style = CS_HREDRAW | CS_VREDRAW;
    windowClass.lpfnWndProc = &RulesWindow::windowProc;
    windowClass.hInstance = instance;
    windowClass.hCursor = LoadCursorW(nullptr, IDC_ARROW);
    windowClass.hIcon = LoadIconW(nullptr, IDI_APPLICATION);
    windowClass.hbrBackground = reinterpret_cast<HBRUSH>(COLOR_WINDOW + 1);
    windowClass.lpszClassName = kWindowClass;
    if (RegisterClassExW(&windowClass) == 0 && GetLastError() != ERROR_CLASS_ALREADY_EXISTS) {
        return false;
    }

    RECT parentRect{};
    GetWindowRect(parent_, &parentRect);
    const int width = 880;
    const int height = 720;
    const int x = parentRect.left + (parentRect.right - parentRect.left - width) / 2;
    const int y = parentRect.top + (parentRect.bottom - parentRect.top - height) / 2;

    running_ = true;
    hwnd_ = CreateWindowExW(
            WS_EX_DLGMODALFRAME | WS_EX_TOOLWINDOW,
            kWindowClass,
            L"规则和难度",
            WS_POPUP | WS_CAPTION | WS_SYSMENU,
            x,
            y,
            width,
            height,
            parent_,
            nullptr,
            instance,
            this
    );
    if (hwnd_ == nullptr) {
        running_ = false;
        return false;
    }

    EnableWindow(parent_, FALSE);
    ShowWindow(hwnd_, SW_SHOW);
    UpdateWindow(hwnd_);

    MSG message{};
    while (running_ && GetMessageW(&message, nullptr, 0, 0) > 0) {
        TranslateMessage(&message);
        DispatchMessageW(&message);
    }

    EnableWindow(parent_, TRUE);
    SetActiveWindow(parent_);
    if (hwnd_ != nullptr && IsWindow(hwnd_)) {
        DestroyWindow(hwnd_);
    }
    return accepted_;
}

LRESULT CALLBACK RulesWindow::windowProc(HWND hwnd, UINT message, WPARAM wparam, LPARAM lparam) {
    RulesWindow* self = reinterpret_cast<RulesWindow*>(GetWindowLongPtrW(hwnd, GWLP_USERDATA));
    if (message == WM_NCCREATE) {
        auto* create = reinterpret_cast<CREATESTRUCTW*>(lparam);
        self = static_cast<RulesWindow*>(create->lpCreateParams);
        SetWindowLongPtrW(hwnd, GWLP_USERDATA, reinterpret_cast<LONG_PTR>(self));
        self->hwnd_ = hwnd;
    }
    if (self != nullptr) {
        return self->handleMessage(message, wparam, lparam);
    }
    return DefWindowProcW(hwnd, message, wparam, lparam);
}

LRESULT RulesWindow::handleMessage(UINT message, WPARAM wparam, LPARAM lparam) {
    switch (message) {
        case WM_CREATE:
            createControls();
            return 0;
        case WM_COMMAND: {
            const int id = LOWORD(wparam);
            const int code = HIWORD(wparam);
            switch (id) {
                case ID_OK:
                    if (code == BN_CLICKED) {
                        if (applyValues()) {
                            complete(true);
                        }
                    }
                    break;
                case ID_CANCEL:
                    if (code == BN_CLICKED) {
                        complete(false);
                    }
                    break;
                case ID_TIME_COMBO:
                    if (code == CBN_SELCHANGE) {
                        const std::string mode = comboValue(timeCombo_);
                        EnableWindow(timeEdit_, mode == "custom");
                    }
                    break;
                case ID_GAMERULE_COMBO:
                    if (code == CBN_SELCHANGE) {
                        onGameruleSelected();
                    }
                    break;
                case ID_ADD_RULE:
                    if (code == BN_CLICKED) {
                        onAddGamerule();
                    }
                    break;
                case ID_DELETE_RULE:
                    if (code == BN_CLICKED) {
                        onDeleteGamerule();
                    }
                    break;
                default:
                    break;
            }
            return 0;
        }
        case WM_NOTIFY: {
            auto* header = reinterpret_cast<NMHDR*>(lparam);
            if (header->idFrom == ID_RULE_LIST && header->code == LVN_ITEMCHANGED) {
                onRowSelected();
                return 0;
            }
            break;
        }
        case WM_CTLCOLORSTATIC: {
            HDC dc = reinterpret_cast<HDC>(wparam);
            SetBkMode(dc, TRANSPARENT);
            SetTextColor(dc, GetSysColor(COLOR_WINDOWTEXT));
            return reinterpret_cast<LRESULT>(GetSysColorBrush(COLOR_WINDOW));
        }
        case WM_CLOSE:
            complete(false);
            return 0;
        case WM_DESTROY:
            running_ = false;
            hwnd_ = nullptr;
            if (font_ != nullptr) {
                DeleteObject(font_);
                font_ = nullptr;
            }
            return 0;
        default:
            break;
    }
    return DefWindowProcW(hwnd_, message, wparam, lparam);
}

void RulesWindow::createControls() {
    font_ = CreateFontW(
            -18,
            0,
            0,
            0,
            FW_NORMAL,
            FALSE,
            FALSE,
            FALSE,
            DEFAULT_CHARSET,
            OUT_DEFAULT_PRECIS,
            CLIP_DEFAULT_PRECIS,
            CLEARTYPE_QUALITY,
            DEFAULT_PITCH | FF_DONTCARE,
            L"Microsoft YaHei UI"
    );
    if (font_ == nullptr) {
        font_ = static_cast<HFONT>(GetStockObject(DEFAULT_GUI_FONT));
    }

    const auto label = [this](HWND& target, const wchar_t* text) {
        target = CreateWindowExW(
                0, L"STATIC", text,
                WS_CHILD | WS_VISIBLE | SS_LEFT | SS_CENTERIMAGE,
                0, 0, 0, 0, hwnd_, nullptr, GetModuleHandleW(nullptr), nullptr
        );
    };
    const auto combo = [this](HWND& target, int id, bool editable = false) {
        target = CreateWindowExW(
                WS_EX_CLIENTEDGE, L"COMBOBOX", L"",
                WS_CHILD | WS_VISIBLE | WS_TABSTOP | WS_VSCROLL
                        | (editable ? CBS_DROPDOWN : CBS_DROPDOWNLIST),
                0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(id),
                GetModuleHandleW(nullptr), nullptr
        );
    };
    const auto check = [this](HWND& target, const wchar_t* text) {
        target = CreateWindowExW(
                0, L"BUTTON", text,
                WS_CHILD | WS_VISIBLE | WS_TABSTOP | BS_AUTO3STATE,
                0, 0, 0, 0, hwnd_, nullptr, GetModuleHandleW(nullptr), nullptr
        );
    };
    const auto button = [this](HWND& target, const wchar_t* text, int id) {
        target = CreateWindowExW(
                0, L"BUTTON", text,
                WS_CHILD | WS_VISIBLE | WS_TABSTOP | BS_PUSHBUTTON,
                0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(id),
                GetModuleHandleW(nullptr), nullptr
        );
    };

    label(difficultyLabel_, L"难度");
    combo(difficultyCombo_, 0);
    label(gameModeLabel_, L"游戏模式");
    combo(gameModeCombo_, 0);
    label(spawnHint_, L"刷怪：勾选=开，取消=关，半选=继承");
    check(monstersCheck_, L"怪物");
    check(animalsCheck_, L"动物");
    check(patrolsCheck_, L"巡逻队");
    check(phantomsCheck_, L"幻翼");
    check(traderCheck_, L"流浪商人");
    label(timeLabel_, L"时间");
    combo(timeCombo_, ID_TIME_COMBO);
    timeEdit_ = CreateWindowExW(
            WS_EX_CLIENTEDGE, L"EDIT", L"",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | ES_AUTOHSCROLL,
            0, 0, 0, 0, hwnd_, nullptr, GetModuleHandleW(nullptr), nullptr
    );
    label(weatherLabel_, L"天气");
    combo(weatherCombo_, 0);
    label(cleanupLabel_, L"清理");
    combo(cleanupCombo_, 0);
    label(gameruleLabel_, L"游戏规则");

    gameruleList_ = CreateWindowExW(
            WS_EX_CLIENTEDGE, WC_LISTVIEWW, L"",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | LVS_REPORT | LVS_SINGLESEL | LVS_SHOWSELALWAYS,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_RULE_LIST),
            GetModuleHandleW(nullptr), nullptr
    );
    ListView_SetExtendedListViewStyle(
            gameruleList_,
            LVS_EX_FULLROWSELECT | LVS_EX_GRIDLINES | LVS_EX_DOUBLEBUFFER
    );
    LVCOLUMNW column{};
    column.mask = LVCF_TEXT | LVCF_WIDTH | LVCF_SUBITEM;
    column.pszText = const_cast<wchar_t*>(L"规则 ID");
    column.cx = 300;
    ListView_InsertColumn(gameruleList_, 0, &column);
    column.pszText = const_cast<wchar_t*>(L"值");
    column.cx = 120;
    ListView_InsertColumn(gameruleList_, 1, &column);

    combo(gameruleCombo_, ID_GAMERULE_COMBO);
    gameruleValueEdit_ = CreateWindowExW(
            WS_EX_CLIENTEDGE, L"EDIT", L"",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | ES_AUTOHSCROLL,
            0, 0, 0, 0, hwnd_, nullptr, GetModuleHandleW(nullptr), nullptr
    );
    button(addGameruleButton_, L"添加/更新", ID_ADD_RULE);
    button(deleteGameruleButton_, L"删除", ID_DELETE_RULE);
    label(gameruleHint_, L"值填 true/false 或整数；规则 ID 来自服务端环境");

    button(okButton_, L"确定", ID_OK);
    button(cancelButton_, L"取消", ID_CANCEL);

    HWND controls[] = {
            difficultyLabel_, difficultyCombo_, gameModeLabel_, gameModeCombo_,
            spawnHint_, monstersCheck_, animalsCheck_, patrolsCheck_, phantomsCheck_, traderCheck_,
            timeLabel_, timeCombo_, timeEdit_, weatherLabel_, weatherCombo_,
            cleanupLabel_, cleanupCombo_, gameruleLabel_, gameruleList_, gameruleCombo_,
            gameruleValueEdit_, addGameruleButton_, deleteGameruleButton_, gameruleHint_,
            okButton_, cancelButton_,
    };
    for (HWND control : controls) {
        SendMessageW(control, WM_SETFONT, reinterpret_cast<WPARAM>(font_), TRUE);
    }

    populateCombo(difficultyCombo_, {"inherit", "peaceful", "easy", "normal", "hard"}, "inherit");
    populateCombo(gameModeCombo_, {"inherit", "survival", "creative", "adventure", "spectator"}, "inherit");
    populateCombo(timeCombo_, {"inherit", "day", "noon", "sunset", "night", "midnight", "custom"}, "inherit");
    populateCombo(weatherCombo_, {"inherit", "clear", "rain", "thunder"}, "inherit");
    populateCombo(cleanupCombo_, {"remove", "keep", "off"}, "remove");
    std::vector<std::string> gamerules;
    gamerules.reserve(environment_.gamerules.size());
    for (const GameruleInfo& gamerule : environment_.gamerules) {
        gamerules.push_back(gamerule.id);
    }
    populateCombo(gameruleCombo_, gamerules, gamerules.empty() ? "" : gamerules.front());

    layoutControls();
    loadValues();
}

void RulesWindow::layoutControls() {
    RECT client{};
    GetClientRect(hwnd_, &client);
    const int width = client.right;
    const int height = client.bottom;
    const int left = 16;
    int y = 16;

    MoveWindow(difficultyLabel_, left, y, 120, 20, TRUE);
    y += 22;
    MoveWindow(difficultyCombo_, left, y, 220, 220, TRUE);
    y += 36;

    MoveWindow(gameModeLabel_, left, y, 120, 20, TRUE);
    y += 22;
    MoveWindow(gameModeCombo_, left, y, 220, 220, TRUE);
    y += 36;

    MoveWindow(spawnHint_, left, y, 350, 20, TRUE);
    y += 22;
    MoveWindow(monstersCheck_, left, y, 200, 24, TRUE);
    y += 26;
    MoveWindow(animalsCheck_, left, y, 200, 24, TRUE);
    y += 26;
    MoveWindow(patrolsCheck_, left, y, 200, 24, TRUE);
    y += 26;
    MoveWindow(phantomsCheck_, left, y, 200, 24, TRUE);
    y += 26;
    MoveWindow(traderCheck_, left, y, 200, 24, TRUE);
    y += 36;

    MoveWindow(timeLabel_, left, y, 120, 20, TRUE);
    y += 22;
    MoveWindow(timeCombo_, left, y, 220, 220, TRUE);
    MoveWindow(timeEdit_, left + 228, y, 100, 24, TRUE);
    y += 36;

    MoveWindow(weatherLabel_, left, y, 120, 20, TRUE);
    y += 22;
    MoveWindow(weatherCombo_, left, y, 220, 200, TRUE);
    y += 36;

    MoveWindow(cleanupLabel_, left, y, 120, 20, TRUE);
    y += 22;
    MoveWindow(cleanupCombo_, left, y, 220, 200, TRUE);

    const int right = 400;
    const int rightWidth = std::max(200, width - right - 16);
    const int listY = 40;
    const int footerY = height - 40;
    const int listHeight = std::max(200, footerY - listY - 170);
    MoveWindow(gameruleLabel_, right, 16, rightWidth, 20, TRUE);
    MoveWindow(gameruleList_, right, listY, rightWidth, listHeight, TRUE);
    const int comboY = listY + listHeight + 10;
    MoveWindow(gameruleCombo_, right, comboY, std::min(300, rightWidth), 240, TRUE);
    MoveWindow(gameruleValueEdit_, right + std::min(308, rightWidth), comboY, 120, 24, TRUE);
    const int buttonY = comboY + 34;
    MoveWindow(addGameruleButton_, right, buttonY, 120, 26, TRUE);
    MoveWindow(deleteGameruleButton_, right + 128, buttonY, 100, 26, TRUE);
    MoveWindow(gameruleHint_, right, buttonY + 34, rightWidth, 40, TRUE);

    MoveWindow(okButton_, width - 220, footerY, 96, 28, TRUE);
    MoveWindow(cancelButton_, width - 116, footerY, 96, 28, TRUE);
}

void RulesWindow::loadValues() {
    selectCombo(difficultyCombo_, utf8ToWide(valueString(original_, "difficulty", "inherit")));
    selectCombo(gameModeCombo_, utf8ToWide(valueString(original_, "game_mode", "inherit")));

    const auto spawnIt = original_.find("spawn");
    const json* spawn = spawnIt != original_.end() && spawnIt->is_object()
            ? &*spawnIt
            : nullptr;
    setTriState(monstersCheck_, spawn, "monsters");
    setTriState(animalsCheck_, spawn, "animals");
    setTriState(patrolsCheck_, spawn, "patrols");
    setTriState(phantomsCheck_, spawn, "phantoms");
    setTriState(traderCheck_, spawn, "wandering_trader");

    const auto timeIt = original_.find("time");
    if (timeIt != original_.end() && timeIt->is_number()) {
        selectCombo(timeCombo_, L"custom");
        setText(timeEdit_, utf8ToWide(timeIt->dump()));
        EnableWindow(timeEdit_, TRUE);
    } else {
        selectCombo(timeCombo_, L"inherit");
        setText(timeEdit_, L"");
        EnableWindow(timeEdit_, FALSE);
    }

    selectCombo(weatherCombo_, utf8ToWide(valueString(original_, "weather", "inherit")));
    selectCombo(cleanupCombo_, utf8ToWide(valueString(original_, "cleanup", "remove")));

    gameruleValues_.clear();
    const auto gamerulesIt = original_.find("gamerules");
    if (gamerulesIt != original_.end() && gamerulesIt->is_object()) {
        for (const auto& entry : gamerulesIt->items()) {
            if (entry.value().is_boolean()) {
                gameruleValues_[entry.key()] = entry.value().get<bool>() ? "true" : "false";
            } else if (entry.value().is_number()) {
                gameruleValues_[entry.key()] = entry.value().dump();
            }
        }
    }
    refreshGameruleList();
    if (!gameruleOrder_.empty()) {
        ListView_SetItemState(
                gameruleList_,
                0,
                LVIS_SELECTED | LVIS_FOCUSED,
                LVIS_SELECTED | LVIS_FOCUSED
        );
    }
}

bool RulesWindow::applyValues() {
    json result = original_;

    const std::string difficulty = comboValue(difficultyCombo_);
    if (difficulty == "inherit" || difficulty.empty()) {
        result.erase("difficulty");
    } else {
        result["difficulty"] = difficulty;
    }

    const std::string gameMode = comboValue(gameModeCombo_);
    if (gameMode == "inherit" || gameMode.empty()) {
        result.erase("game_mode");
    } else {
        result["game_mode"] = gameMode;
    }

    json spawn = json::object();
    addTriState(spawn, "monsters", monstersCheck_);
    addTriState(spawn, "animals", animalsCheck_);
    addTriState(spawn, "patrols", patrolsCheck_);
    addTriState(spawn, "phantoms", phantomsCheck_);
    addTriState(spawn, "wandering_trader", traderCheck_);
    if (spawn.empty()) {
        result.erase("spawn");
    } else {
        result["spawn"] = spawn;
    }

    const std::string timeMode = comboValue(timeCombo_);
    if (timeMode == "inherit" || timeMode.empty()) {
        result.erase("time");
    } else if (timeMode == "custom") {
        const std::wstring text = trim(getText(timeEdit_));
        try {
            const long value = std::stol(text);
            if (value < 0 || value > 24000) {
                MessageBoxW(hwnd_, L"时间必须是 0 到 24000", L"时间", MB_OK | MB_ICONWARNING);
                return false;
            }
            result["time"] = value;
        } catch (const std::exception&) {
            MessageBoxW(hwnd_, L"时间必须是整数", L"时间", MB_OK | MB_ICONWARNING);
            return false;
        }
    } else {
        result["time"] = timePreset(timeMode);
    }

    const std::string weather = comboValue(weatherCombo_);
    if (weather == "inherit" || weather.empty()) {
        result.erase("weather");
    } else {
        result["weather"] = weather;
    }

    const std::string cleanup = comboValue(cleanupCombo_);
    if (!cleanup.empty()) {
        result["cleanup"] = cleanup;
    }

    json gamerules = json::object();
    for (const auto& entry : gameruleValues_) {
        std::string type = ruleType(environment_, entry.first);
        if (type.empty()) {
            const std::string& value = entry.second;
            type = (value == "true" || value == "false") ? "bool" : "int";
        }
        if (type == "bool") {
            gamerules[entry.first] = lower(entry.second) == "true";
        } else {
            try {
                gamerules[entry.first] = std::stoll(entry.second);
            } catch (const std::exception&) {
                MessageBoxW(
                        hwnd_,
                        (L"规则 " + utf8ToWide(entry.first) + L" 的值必须是整数").c_str(),
                        L"游戏规则",
                        MB_OK | MB_ICONWARNING
                );
                return false;
            }
        }
    }
    if (gamerules.empty()) {
        result.erase("gamerules");
    } else {
        result["gamerules"] = gamerules;
    }

    result_ = result;
    return true;
}

void RulesWindow::refreshGameruleList() {
    ListView_DeleteAllItems(gameruleList_);
    gameruleOrder_.clear();
    int row = 0;
    for (const auto& entry : gameruleValues_) {
        gameruleOrder_.push_back(entry.first);
        const std::wstring id = utf8ToWide(entry.first);
        LVITEMW item{};
        item.mask = LVIF_TEXT;
        item.iItem = row;
        item.pszText = const_cast<wchar_t*>(id.c_str());
        SendMessageW(gameruleList_, LVM_INSERTITEMW, 0, reinterpret_cast<LPARAM>(&item));
        setSubItem(gameruleList_, row, 1, utf8ToWide(entry.second));
        row++;
    }
}

void RulesWindow::onGameruleSelected() {
    const std::string id = comboValue(gameruleCombo_);
    const auto it = gameruleValues_.find(id);
    setText(gameruleValueEdit_, it == gameruleValues_.end() ? L"" : utf8ToWide(it->second));
}

void RulesWindow::onRowSelected() {
    const int row = ListView_GetNextItem(gameruleList_, -1, LVNI_SELECTED);
    if (row < 0 || row >= static_cast<int>(gameruleOrder_.size())) {
        return;
    }
    const std::string& id = gameruleOrder_[static_cast<size_t>(row)];
    selectCombo(gameruleCombo_, utf8ToWide(id));
    setText(gameruleValueEdit_, utf8ToWide(gameruleValues_[id]));
}

void RulesWindow::onAddGamerule() {
    const std::string id = comboValue(gameruleCombo_);
    if (id.empty()) {
        MessageBoxW(hwnd_, L"先选择服务端导出的规则 ID", L"游戏规则", MB_OK | MB_ICONWARNING);
        return;
    }
    const std::string type = ruleType(environment_, id);
    if (type.empty()) {
        MessageBoxW(hwnd_, L"这个规则不在服务端环境列表里", L"游戏规则", MB_OK | MB_ICONWARNING);
        return;
    }
    const std::string value = wideToUtf8(trim(getText(gameruleValueEdit_)));
    if (type == "bool") {
        const std::string normalized = lower(value);
        if (normalized != "true" && normalized != "false") {
            MessageBoxW(hwnd_, L"布尔规则只能填 true 或 false", L"游戏规则", MB_OK | MB_ICONWARNING);
            return;
        }
        gameruleValues_[id] = normalized;
    } else {
        try {
            gameruleValues_[id] = std::to_string(std::stoll(value));
        } catch (const std::exception&) {
            MessageBoxW(hwnd_, L"整数规则必须填整数", L"游戏规则", MB_OK | MB_ICONWARNING);
            return;
        }
    }
    refreshGameruleList();
    for (int row = 0; row < static_cast<int>(gameruleOrder_.size()); row++) {
        if (gameruleOrder_[static_cast<size_t>(row)] == id) {
            ListView_SetItemState(
                    gameruleList_,
                    row,
                    LVIS_SELECTED | LVIS_FOCUSED,
                    LVIS_SELECTED | LVIS_FOCUSED
            );
            ListView_EnsureVisible(gameruleList_, row, FALSE);
            break;
        }
    }
}

void RulesWindow::onDeleteGamerule() {
    const int row = ListView_GetNextItem(gameruleList_, -1, LVNI_SELECTED);
    if (row < 0 || row >= static_cast<int>(gameruleOrder_.size())) {
        return;
    }
    gameruleValues_.erase(gameruleOrder_[static_cast<size_t>(row)]);
    refreshGameruleList();
    setText(gameruleValueEdit_, L"");
}

void RulesWindow::complete(bool accepted) {
    accepted_ = accepted;
    if (hwnd_ != nullptr) {
        DestroyWindow(hwnd_);
    }
}

} // namespace dmui
