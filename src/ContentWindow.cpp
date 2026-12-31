#include "ContentWindow.h"

#include <windows.h>
#include <commctrl.h>

#include <algorithm>
#include <cctype>
#include <iterator>
#include <set>
#include <sstream>

#include "Utf8.h"

namespace dmui {
namespace {

constexpr wchar_t kWindowClass[] = L"DimensionContentWindow";

enum ControlId : int {
    ID_OK = 3001,
    ID_CANCEL = 3002,
    ID_DEFAULT = 3003,
    ID_UNKNOWN = 3004,
    ID_CATEGORY = 3005,
    ID_SEARCH = 3006,
    ID_LIST = 3007,
    ID_ALL = 3008,
    ID_NONE = 3009,
};

const char* const kCategories[] = {
        "mods", "items", "blocks", "entities", "recipes", "structures", "loot", "features", "biomes"
};
const wchar_t* const kCategoryLabels[] = {
        L"模组", L"物品", L"方块", L"实体", L"配方", L"结构", L"战利品", L"特征", L"群系"
};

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

std::string lower(std::string text) {
    std::transform(text.begin(), text.end(), text.begin(), [](unsigned char ch) {
        return static_cast<char>(std::tolower(ch));
    });
    return text;
}

std::string stringValue(const ConfigStore::json& object, const char* key, const std::string& fallback) {
    if (!object.is_object()) {
        return fallback;
    }
    const auto it = object.find(key);
    if (it == object.end() || !it->is_string()) {
        return fallback;
    }
    return it->get<std::string>();
}

std::set<std::string> stringSet(const ConfigStore::json& object, const char* key) {
    std::set<std::string> result;
    if (!object.is_object()) {
        return result;
    }
    const auto it = object.find(key);
    if (it == object.end() || !it->is_array()) {
        return result;
    }
    for (const auto& value : *it) {
        if (value.is_string()) {
            result.insert(value.get<std::string>());
        }
    }
    return result;
}

std::wstring ruleText(bool checked, const std::string& defaultRule) {
    if (!checked) {
        return L"默认";
    }
    return defaultRule == "allow" ? L"拒绝" : L"允许";
}

void setSubItem(HWND list, int row, int column, const std::wstring& text) {
    std::wstring copy = text;
    LVITEMW item{};
    item.iSubItem = column;
    item.pszText = copy.data();
    SendMessageW(list, LVM_SETITEMTEXTW, static_cast<WPARAM>(row), reinterpret_cast<LPARAM>(&item));
}

} // namespace

ContentWindow::ContentWindow(
        HWND parent,
        const ServerEnvironment& environment,
        ConfigStore::json& content
) : parent_(parent),
    environment_(environment),
    result_(content),
    content_(content.is_object() ? content : ConfigStore::json::object()) {
}

bool ContentWindow::edit(HWND parent, const ServerEnvironment& environment, ConfigStore::json& content) {
    ContentWindow window(parent, environment, content);
    return window.run();
}

bool ContentWindow::run() {
    HINSTANCE instance = GetModuleHandleW(nullptr);
    WNDCLASSEXW windowClass{};
    windowClass.cbSize = sizeof(windowClass);
    windowClass.style = CS_HREDRAW | CS_VREDRAW;
    windowClass.lpfnWndProc = &ContentWindow::windowProc;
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
    const int width = 980;
    const int height = 720;
    const int x = parentRect.left + (parentRect.right - parentRect.left - width) / 2;
    const int y = parentRect.top + (parentRect.bottom - parentRect.top - height) / 2;

    running_ = true;
    hwnd_ = CreateWindowExW(
            WS_EX_DLGMODALFRAME | WS_EX_TOOLWINDOW,
            kWindowClass,
            L"内容策略",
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
    if (font_ != nullptr) {
        DeleteObject(font_);
        font_ = nullptr;
    }
    return accepted_;
}

LRESULT CALLBACK ContentWindow::windowProc(HWND hwnd, UINT message, WPARAM wparam, LPARAM lparam) {
    ContentWindow* self = reinterpret_cast<ContentWindow*>(GetWindowLongPtrW(hwnd, GWLP_USERDATA));
    if (message == WM_NCCREATE) {
        auto* create = reinterpret_cast<CREATESTRUCTW*>(lparam);
        self = static_cast<ContentWindow*>(create->lpCreateParams);
        SetWindowLongPtrW(hwnd, GWLP_USERDATA, reinterpret_cast<LONG_PTR>(self));
        self->hwnd_ = hwnd;
    }
    if (self != nullptr) {
        return self->handleMessage(message, wparam, lparam);
    }
    return DefWindowProcW(hwnd, message, wparam, lparam);
}

LRESULT ContentWindow::handleMessage(UINT message, WPARAM wparam, LPARAM lparam) {
    switch (message) {
        case WM_CREATE:
            createControls();
            loadFromJson();
            return 0;
        case WM_SIZE:
            layoutControls();
            return 0;
        case WM_COMMAND: {
            const int id = LOWORD(wparam);
            const int code = HIWORD(wparam);
            if (updating_) {
                return 0;
            }
            switch (id) {
                case ID_DEFAULT:
                    if (code == CBN_SELCHANGE) {
                        onDefaultChanged();
                    }
                    break;
                case ID_UNKNOWN:
                    if (code == CBN_SELCHANGE) {
                        const int index = static_cast<int>(SendMessageW(unknownCombo_, CB_GETCURSEL, 0, 0));
                        content_["unknown"] = index == 0 ? "allow" : index == 1 ? "deny" : "deny_and_log";
                    }
                    break;
                case ID_CATEGORY:
                    if (code == CBN_SELCHANGE) {
                        onCategoryChanged();
                    }
                    break;
                case ID_SEARCH:
                    if (code == EN_CHANGE) {
                        rebuildList();
                    }
                    break;
                case ID_ALL:
                    if (code == BN_CLICKED) {
                        setAll(true);
                    }
                    break;
                case ID_NONE:
                    if (code == BN_CLICKED) {
                        setAll(false);
                    }
                    break;
                case ID_OK:
                    if (code == BN_CLICKED) {
                        complete(true);
                    }
                    break;
                case ID_CANCEL:
                    if (code == BN_CLICKED) {
                        complete(false);
                    }
                    break;
                default:
                    break;
            }
            return 0;
        }
        case WM_NOTIFY: {
            auto* header = reinterpret_cast<NMHDR*>(lparam);
            if (header->idFrom == ID_LIST && header->code == LVN_ITEMCHANGED) {
                auto* info = reinterpret_cast<NMLISTVIEW*>(lparam);
                if (info->iItem >= 0
                        && (info->uChanged & LVIF_STATE) != 0
                        && (info->uOldState & LVIS_STATEIMAGEMASK)
                                != (info->uNewState & LVIS_STATEIMAGEMASK)) {
                    onItemChanged(info->iItem);
                }
                return 0;
            }
            break;
        }
        case WM_CLOSE:
            complete(false);
            return 0;
        default:
            break;
    }
    return DefWindowProcW(hwnd_, message, wparam, lparam);
}

void ContentWindow::createControls() {
    font_ = CreateFontW(
            -18, 0, 0, 0, FW_NORMAL, FALSE, FALSE, FALSE, DEFAULT_CHARSET,
            OUT_DEFAULT_PRECIS, CLIP_DEFAULT_PRECIS, CLEARTYPE_QUALITY,
            DEFAULT_PITCH | FF_DONTCARE, L"Microsoft YaHei UI"
    );
    if (font_ == nullptr) {
        font_ = static_cast<HFONT>(GetStockObject(DEFAULT_GUI_FONT));
    }

    const auto label = [this](const wchar_t* text) {
        HWND control = CreateWindowExW(
                0, L"STATIC", text,
                WS_CHILD | WS_VISIBLE | SS_LEFT | SS_CENTERIMAGE,
                0, 0, 0, 0, hwnd_, nullptr, GetModuleHandleW(nullptr), nullptr
        );
        SendMessageW(control, WM_SETFONT, reinterpret_cast<WPARAM>(font_), TRUE);
        return control;
    };

    defaultLabel_ = label(L"默认");
    unknownLabel_ = label(L"未知 ID");
    categoryLabel_ = label(L"分类");
    searchLabel_ = label(L"搜索");

    unknownCombo_ = CreateWindowExW(
            WS_EX_CLIENTEDGE, L"COMBOBOX", L"",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | CBS_DROPDOWNLIST | WS_VSCROLL,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_UNKNOWN), GetModuleHandleW(nullptr), nullptr
    );
    categoryCombo_ = CreateWindowExW(
            WS_EX_CLIENTEDGE, L"COMBOBOX", L"",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | CBS_DROPDOWNLIST | WS_VSCROLL,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_CATEGORY), GetModuleHandleW(nullptr), nullptr
    );
    searchEdit_ = CreateWindowExW(
            WS_EX_CLIENTEDGE, L"EDIT", L"",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | ES_AUTOHSCROLL,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_SEARCH), GetModuleHandleW(nullptr), nullptr
    );

    listView_ = CreateWindowExW(
            WS_EX_CLIENTEDGE, WC_LISTVIEWW, L"",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | LVS_REPORT | LVS_SINGLESEL | LVS_SHOWSELALWAYS,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_LIST), GetModuleHandleW(nullptr), nullptr
    );
    ListView_SetExtendedListViewStyle(
            listView_,
            LVS_EX_FULLROWSELECT | LVS_EX_GRIDLINES | LVS_EX_DOUBLEBUFFER | LVS_EX_CHECKBOXES
    );
    LVCOLUMNW column{};
    column.mask = LVCF_TEXT | LVCF_WIDTH | LVCF_SUBITEM;
    column.pszText = const_cast<wchar_t*>(L"ID");
    column.cx = 760;
    ListView_InsertColumn(listView_, 0, &column);
    column.pszText = const_cast<wchar_t*>(L"规则");
    column.cx = 140;
    ListView_InsertColumn(listView_, 1, &column);

    hintText_ = CreateWindowExW(
            0, L"STATIC", L"勾选 = 与默认相反；未勾选 = 跟随默认",
            WS_CHILD | WS_VISIBLE | SS_LEFT | SS_CENTERIMAGE,
            0, 0, 0, 0, hwnd_, nullptr, GetModuleHandleW(nullptr), nullptr
    );
    countText_ = CreateWindowExW(
            0, L"STATIC", L"",
            WS_CHILD | WS_VISIBLE | SS_LEFT | SS_CENTERIMAGE,
            0, 0, 0, 0, hwnd_, nullptr, GetModuleHandleW(nullptr), nullptr
    );
    allButton_ = CreateWindowExW(
            0, L"BUTTON", L"全选",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | BS_PUSHBUTTON,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_ALL), GetModuleHandleW(nullptr), nullptr
    );
    noneButton_ = CreateWindowExW(
            0, L"BUTTON", L"全不选",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | BS_PUSHBUTTON,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_NONE), GetModuleHandleW(nullptr), nullptr
    );
    okButton_ = CreateWindowExW(
            0, L"BUTTON", L"确定",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | BS_DEFPUSHBUTTON,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_OK), GetModuleHandleW(nullptr), nullptr
    );
    cancelButton_ = CreateWindowExW(
            0, L"BUTTON", L"取消",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | BS_PUSHBUTTON,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_CANCEL), GetModuleHandleW(nullptr), nullptr
    );

    defaultCombo_ = CreateWindowExW(
            0, L"COMBOBOX", L"",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | CBS_DROPDOWNLIST | WS_VSCROLL,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_DEFAULT), GetModuleHandleW(nullptr), nullptr
    );
    HWND controls[] = {
            defaultCombo_, unknownCombo_, categoryCombo_, searchEdit_, listView_,
            hintText_, countText_, allButton_, noneButton_, okButton_, cancelButton_
    };
    for (HWND control : controls) {
        SendMessageW(control, WM_SETFONT, reinterpret_cast<WPARAM>(font_), TRUE);
    }
    for (HWND control : {defaultLabel_, unknownLabel_, categoryLabel_, searchLabel_}) {
        SendMessageW(control, WM_SETFONT, reinterpret_cast<WPARAM>(font_), TRUE);
    }

    const wchar_t* defaults[] = {L"允许", L"拒绝"};
    for (const wchar_t* value : defaults) {
        SendMessageW(defaultCombo_, CB_ADDSTRING, 0, reinterpret_cast<LPARAM>(value));
    }
    const wchar_t* unknowns[] = {L"允许", L"拒绝", L"拒绝并记录"};
    for (const wchar_t* value : unknowns) {
        SendMessageW(unknownCombo_, CB_ADDSTRING, 0, reinterpret_cast<LPARAM>(value));
    }
    for (const wchar_t* value : kCategoryLabels) {
        SendMessageW(categoryCombo_, CB_ADDSTRING, 0, reinterpret_cast<LPARAM>(value));
    }
    layoutControls();
}

void ContentWindow::layoutControls() {
    RECT client{};
    GetClientRect(hwnd_, &client);
    const int width = client.right - client.left;
    const int height = client.bottom - client.top;
    const int margin = 12;
    const int row = 26;
    const int top = 12;

    MoveWindow(defaultLabel_, margin, top + 3, 46, 20, TRUE);
    MoveWindow(defaultCombo_, margin + 50, top, 100, 200, TRUE);
    MoveWindow(unknownLabel_, margin + 166, top + 3, 66, 20, TRUE);
    MoveWindow(unknownCombo_, margin + 236, top, 130, 200, TRUE);
    MoveWindow(categoryLabel_, margin + 382, top + 3, 46, 20, TRUE);
    MoveWindow(categoryCombo_, margin + 432, top, 130, 200, TRUE);
    MoveWindow(searchLabel_, margin + 578, top + 3, 46, 20, TRUE);
    MoveWindow(searchEdit_, margin + 628, top, std::max(100, width - margin - 628), 24, TRUE);

    const int listY = top + row + 12;
    const int bottom = 48;
    const int listHeight = std::max(120, height - listY - bottom - 34);
    MoveWindow(listView_, margin, listY, width - 2 * margin, listHeight, TRUE);

    const int infoY = listY + listHeight + 8;
    MoveWindow(hintText_, margin, infoY, std::max(200, width - 2 * margin - 260), 22, TRUE);
    MoveWindow(countText_, width - margin - 240, infoY, 240, 22, TRUE);

    const int buttonsY = height - 38;
    MoveWindow(allButton_, margin, buttonsY, 90, 26, TRUE);
    MoveWindow(noneButton_, margin + 98, buttonsY, 90, 26, TRUE);
    MoveWindow(okButton_, width - margin - 200, buttonsY, 92, 26, TRUE);
    MoveWindow(cancelButton_, width - margin - 100, buttonsY, 92, 26, TRUE);
}

void ContentWindow::loadFromJson() {
    content_ = result_.is_object() ? result_ : ConfigStore::json::object();
    if (!content_["default"].is_string()) {
        content_["default"] = "allow";
    }
    if (!content_["unknown"].is_string()) {
        content_["unknown"] = "deny_and_log";
    }
    updating_ = true;
    SendMessageW(defaultCombo_, CB_SETCURSEL, defaultRule() == "allow" ? 0 : 1, 0);
    const std::string unknown = stringValue(content_, "unknown", "deny_and_log");
    SendMessageW(
            unknownCombo_, CB_SETCURSEL,
            unknown == "allow" ? 0 : unknown == "deny" ? 1 : 2,
            0
    );
    SendMessageW(categoryCombo_, CB_SETCURSEL, categoryIndex(category_), 0);
    updating_ = false;
    rebuildList();
}

std::string ContentWindow::defaultRule() const {
    return stringValue(content_, "default", "allow") == "deny" ? "deny" : "allow";
}

std::string ContentWindow::oppositeRule() const {
    return defaultRule() == "allow" ? "deny" : "allow";
}

std::string ContentWindow::currentCategory() const {
    return category_;
}

ConfigStore::json& ContentWindow::categoryJson() {
    if (!content_[category_].is_object()) {
        content_[category_] = ConfigStore::json::object();
    }
    return content_[category_];
}

std::vector<std::string> ContentWindow::catalog() const {
    std::set<std::string> ids;
    if (category_ == "mods") {
        for (const std::string& id : collectModIds(environment_)) {
            ids.insert(id);
        }
        if (content_["mods"].is_object()) {
            for (auto it = content_["mods"].begin(); it != content_["mods"].end(); ++it) {
                ids.insert(it.key());
            }
        }
    } else {
        const std::vector<std::string>* source = nullptr;
        if (category_ == "items") {
            source = &environment_.items;
        } else if (category_ == "blocks") {
            source = &environment_.blocks;
        } else if (category_ == "entities") {
            source = &environment_.entities;
        } else if (category_ == "structures") {
            source = &environment_.structures;
        } else if (category_ == "features") {
            source = &environment_.features;
        } else if (category_ == "biomes") {
            source = &environment_.biomes;
        }
        if (source != nullptr) {
            ids.insert(source->begin(), source->end());
        }
        const auto categoryIt = content_.find(category_);
        if (categoryIt != content_.end() && categoryIt->is_object()) {
            for (const char* key : {"allow", "deny"}) {
                const auto listIt = categoryIt->find(key);
                if (listIt != categoryIt->end() && listIt->is_array()) {
                    for (const auto& value : *listIt) {
                        if (value.is_string()) {
                            ids.insert(value.get<std::string>());
                        }
                    }
                }
            }
        }
    }
    return std::vector<std::string>(ids.begin(), ids.end());
}

bool ContentWindow::checkedFor(const std::string& id) const {
    const std::string opposite = oppositeRule();
    if (category_ == "mods") {
        if (!content_["mods"].is_object()) {
            return false;
        }
        const auto it = content_["mods"].find(id);
        return it != content_["mods"].end() && it->is_string() && it->get<std::string>() == opposite;
    }
    const auto categoryIt = content_.find(category_);
    if (categoryIt == content_.end() || !categoryIt->is_object()) {
        return false;
    }
    const auto listIt = categoryIt->find(opposite);
    if (listIt == categoryIt->end() || !listIt->is_array()) {
        return false;
    }
    return std::find(listIt->begin(), listIt->end(), id) != listIt->end();
}

void ContentWindow::setRule(const std::string& id, bool checked) {
    const std::string opposite = oppositeRule();
    if (category_ == "mods") {
        if (!content_["mods"].is_object()) {
            content_["mods"] = ConfigStore::json::object();
        }
        if (checked) {
            content_["mods"][id] = opposite;
        } else {
            content_["mods"].erase(id);
        }
        return;
    }
    ConfigStore::json& category = categoryJson();
    for (const char* key : {"allow", "deny"}) {
        if (!category[key].is_array()) {
            category[key] = ConfigStore::json::array();
        }
        auto& array = category[key];
        for (auto it = array.begin(); it != array.end();) {
            if (it->is_string() && it->get<std::string>() == id) {
                it = array.erase(it);
            } else {
                ++it;
            }
        }
    }
    if (checked) {
        category[opposite].push_back(id);
    }
}

void ContentWindow::rebuildList() {
    updating_ = true;
    ListView_DeleteAllItems(listView_);
    visible_.clear();
    const std::string filter = lower(wideToUtf8(getText(searchEdit_)));
    for (const std::string& id : catalog()) {
        if (!filter.empty() && lower(id).find(filter) == std::string::npos) {
            continue;
        }
        const int row = static_cast<int>(visible_.size());
        visible_.push_back(id);
        std::wstring wide = utf8ToWide(id);
        LVITEMW item{};
        item.mask = LVIF_TEXT;
        item.iItem = row;
        item.pszText = wide.data();
        const int inserted = static_cast<int>(SendMessageW(
                listView_, LVM_INSERTITEMW, 0, reinterpret_cast<LPARAM>(&item)
        ));
        const bool checked = checkedFor(id);
        ListView_SetCheckState(listView_, inserted, checked);
        setSubItem(listView_, inserted, 1, ruleText(checked, defaultRule()));
    }
    updating_ = false;
    refreshCount();
}

void ContentWindow::refreshRuleColumn(int row) {
    if (row < 0 || static_cast<size_t>(row) >= visible_.size()) {
        return;
    }
    const bool checked = ListView_GetCheckState(listView_, row) != 0;
    setSubItem(listView_, row, 1, ruleText(checked, defaultRule()));
}

void ContentWindow::refreshCount() {
    int checked = 0;
    for (int row = 0; row < static_cast<int>(visible_.size()); ++row) {
        if (ListView_GetCheckState(listView_, row) != 0) {
            checked++;
        }
    }
    std::wstring text = L"共 " + std::to_wstring(visible_.size())
            + L" 项，已勾选 " + std::to_wstring(checked);
    setText(countText_, text);
}

void ContentWindow::onItemChanged(int row) {
    if (updating_ || row < 0 || static_cast<size_t>(row) >= visible_.size()) {
        return;
    }
    const bool checked = ListView_GetCheckState(listView_, row) != 0;
    setRule(visible_[static_cast<size_t>(row)], checked);
    refreshRuleColumn(row);
    refreshCount();
}

void ContentWindow::onDefaultChanged() {
    const int index = static_cast<int>(SendMessageW(defaultCombo_, CB_GETCURSEL, 0, 0));
    content_["default"] = index == 0 ? "allow" : "deny";
    rebuildList();
}

void ContentWindow::onCategoryChanged() {
    const int index = static_cast<int>(SendMessageW(categoryCombo_, CB_GETCURSEL, 0, 0));
    const std::string next = categoryKey(index);
    if (next.empty() || next == category_) {
        return;
    }
    category_ = next;
    rebuildList();
}

void ContentWindow::setAll(bool checked) {
    for (int row = 0; row < static_cast<int>(visible_.size()); ++row) {
        setRule(visible_[static_cast<size_t>(row)], checked);
    }
    updating_ = true;
    for (int row = 0; row < static_cast<int>(visible_.size()); ++row) {
        ListView_SetCheckState(listView_, row, checked);
        setSubItem(listView_, row, 1, ruleText(checked, defaultRule()));
    }
    updating_ = false;
    refreshCount();
}

void ContentWindow::complete(bool accepted) {
    if (!running_) {
        return;
    }
    if (accepted) {
        content_["default"] = defaultRule();
        const int unknownIndex = static_cast<int>(SendMessageW(unknownCombo_, CB_GETCURSEL, 0, 0));
        content_["unknown"] = unknownIndex == 0 ? "allow" : unknownIndex == 1 ? "deny" : "deny_and_log";
        if (!content_["mods"].is_object()) {
            content_["mods"] = ConfigStore::json::object();
        }
        for (const char* key : kCategories) {
            if (std::string(key) == "mods") {
                continue;
            }
            ConfigStore::json& category = content_[key];
            if (!category.is_object()) {
                category = ConfigStore::json::object();
            }
            for (const char* list : {"allow", "deny"}) {
                std::set<std::string> values = stringSet(category, list);
                category[list] = ConfigStore::json::array();
                for (const std::string& value : values) {
                    category[list].push_back(value);
                }
            }
        }
        result_ = content_;
    }
    accepted_ = accepted;
    running_ = false;
    DestroyWindow(hwnd_);
}

const wchar_t* ContentWindow::categoryLabel(const std::string& key) {
    const int index = categoryIndex(key);
    return index >= 0 ? kCategoryLabels[index] : L"";
}

std::string ContentWindow::categoryKey(int index) {
    if (index < 0 || index >= static_cast<int>(std::size(kCategories))) {
        return {};
    }
    return kCategories[index];
}

int ContentWindow::categoryIndex(const std::string& key) {
    for (int index = 0; index < static_cast<int>(std::size(kCategories)); ++index) {
        if (key == kCategories[index]) {
            return index;
        }
    }
    return 0;
}

} // namespace dmui
