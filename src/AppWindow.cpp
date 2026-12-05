#include "AppWindow.h"

#include <windows.h>
#include <commctrl.h>
#include <objbase.h>
#include <shlobj.h>

#include <algorithm>
#include <cstdio>
#include <string_view>

#include "Utf8.h"

namespace dmui {
namespace {

constexpr wchar_t kWindowClass[] = L"DimensionManagementUI";
constexpr int kMargin = 12;
constexpr int kRowHeight = 26;
constexpr int kButtonWidth = 96;
constexpr int kPanelHeight = 232;

enum ControlId : int {
    ID_CHOOSE = 1001,
    ID_RELOAD = 1002,
    ID_SAVE = 1003,
    ID_LIST = 1004,
    ID_ENABLED = 1005,
    ID_STRUCTURES = 1006,
    ID_SEED = 1007,
    ID_TYPE = 1008,
    ID_GENERATOR = 1009,
    ID_BIOME = 1010,
    ID_NEW = 1011,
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

const json* member(const json& object, const char* key) {
    if (!object.is_object()) {
        return nullptr;
    }
    const auto it = object.find(key);
    return it == object.end() ? nullptr : &*it;
}

std::string stringField(const json& object, const char* key, std::string fallback = {}) {
    const json* value = member(object, key);
    if (value != nullptr && value->is_string()) {
        return value->get<std::string>();
    }
    return fallback;
}

bool boolField(const json& object, const char* key, bool fallback) {
    const json* value = member(object, key);
    if (value != nullptr && value->is_boolean()) {
        return value->get<bool>();
    }
    return fallback;
}

std::string seedText(const json& config) {
    const json* seed = member(config, "seed");
    if (seed == nullptr || seed->is_null()) {
        return {};
    }
    if (seed->is_string()) {
        return seed->get<std::string>();
    }
    return seed->dump();
}

std::string generatorText(const json& config) {
    const json* generator = member(config, "generator");
    if (generator == nullptr || !generator->is_object()) {
        return "-";
    }
    const std::string settings = stringField(*generator, "settings");
    if (!settings.empty()) {
        return settings;
    }
    const std::string type = stringField(*generator, "type");
    return type.empty() ? "-" : type;
}

std::string dimensionTypeText(const json& config) {
    const json* type = member(config, "dimension_type");
    if (type == nullptr || !type->is_object()) {
        return "-";
    }
    const std::string mode = stringField(*type, "mode");
    if (mode == "existing") {
        const std::string id = stringField(*type, "id");
        return id.empty() ? "-" : id;
    }
    if (mode == "preset") {
        const std::string preset = stringField(*type, "preset");
        return preset.empty() ? "preset" : "preset:" + preset;
    }
    if (mode == "raw") {
        return "raw";
    }
    return mode.empty() ? "-" : mode;
}

std::wstring numberText(size_t value) {
    return std::to_wstring(value);
}

void setSubItem(HWND list, int row, int column, const std::wstring& text) {
    std::wstring copy = text;
    LVITEMW item{};
    item.iSubItem = column;
    item.pszText = copy.data();
    SendMessageW(list, LVM_SETITEMTEXTW, static_cast<WPARAM>(row), reinterpret_cast<LPARAM>(&item));
}

} // namespace

AppWindow::~AppWindow() {
    if (font_ != nullptr) {
        DeleteObject(font_);
    }
}

bool AppWindow::create(HINSTANCE instance, int showCommand) {
    instance_ = instance;

    INITCOMMONCONTROLSEX commonControls{};
    commonControls.dwSize = sizeof(commonControls);
    commonControls.dwICC = ICC_LISTVIEW_CLASSES;
    InitCommonControlsEx(&commonControls);

    WNDCLASSEXW windowClass{};
    windowClass.cbSize = sizeof(windowClass);
    windowClass.style = CS_HREDRAW | CS_VREDRAW;
    windowClass.lpfnWndProc = &AppWindow::windowProc;
    windowClass.hInstance = instance;
    windowClass.hCursor = LoadCursorW(nullptr, IDC_ARROW);
    windowClass.hIcon = LoadIconW(nullptr, IDI_APPLICATION);
    windowClass.hbrBackground = reinterpret_cast<HBRUSH>(COLOR_WINDOW + 1);
    windowClass.lpszClassName = kWindowClass;
    if (RegisterClassExW(&windowClass) == 0) {
        return false;
    }

    hwnd_ = CreateWindowExW(
            0,
            kWindowClass,
            L"Dimension Management UI",
            WS_OVERLAPPEDWINDOW,
            CW_USEDEFAULT,
            CW_USEDEFAULT,
            1180,
            780,
            nullptr,
            nullptr,
            instance,
            this
    );
    if (hwnd_ == nullptr) {
        return false;
    }

    ShowWindow(hwnd_, showCommand);
    UpdateWindow(hwnd_);
    loadSettings();
    return true;
}

int AppWindow::run() {
    MSG message{};
    while (GetMessageW(&message, nullptr, 0, 0) > 0) {
        TranslateMessage(&message);
        DispatchMessageW(&message);
    }
    return static_cast<int>(message.wParam);
}

LRESULT CALLBACK AppWindow::windowProc(HWND hwnd, UINT message, WPARAM wparam, LPARAM lparam) {
    AppWindow* self = reinterpret_cast<AppWindow*>(GetWindowLongPtrW(hwnd, GWLP_USERDATA));
    if (message == WM_NCCREATE) {
        auto* create = reinterpret_cast<CREATESTRUCTW*>(lparam);
        self = static_cast<AppWindow*>(create->lpCreateParams);
        SetWindowLongPtrW(hwnd, GWLP_USERDATA, reinterpret_cast<LONG_PTR>(self));
        self->hwnd_ = hwnd;
    }
    if (self != nullptr) {
        return self->handleMessage(message, wparam, lparam);
    }
    return DefWindowProcW(hwnd, message, wparam, lparam);
}

LRESULT AppWindow::handleMessage(UINT message, WPARAM wparam, LPARAM lparam) {
    switch (message) {
        case WM_CREATE:
            createControls();
            return 0;
        case WM_SIZE:
            layoutControls();
            return 0;
        case WM_GETMINMAXINFO: {
            auto* info = reinterpret_cast<MINMAXINFO*>(lparam);
            info->ptMinTrackSize.x = 1000;
            info->ptMinTrackSize.y = 680;
            return 0;
        }
        case WM_COMMAND: {
            const int id = LOWORD(wparam);
            const int code = HIWORD(wparam);
            if (updatingUi_) {
                return 0;
            }
            switch (id) {
                case ID_CHOOSE:
                    if (code == BN_CLICKED) {
                        chooseRootFolder();
                    }
                    break;
                case ID_RELOAD:
                    if (code == BN_CLICKED) {
                        onReload();
                    }
                    break;
                case ID_SAVE:
                    if (code == BN_CLICKED) {
                        onSave();
                    }
                    break;
                case ID_NEW:
                    if (code == BN_CLICKED) {
                        onNewDimension();
                    }
                    break;
                case ID_ENABLED:
                case ID_STRUCTURES:
                    if (code == BN_CLICKED) {
                        dirty_ = true;
                        commitDetail();
                    }
                    break;
                case ID_SEED:
                case ID_TYPE:
                case ID_GENERATOR:
                case ID_BIOME:
                    if (code == EN_CHANGE) {
                        dirty_ = true;
                    } else if (code == EN_KILLFOCUS) {
                        commitDetail();
                    }
                    break;
                default:
                    break;
            }
            return 0;
        }
        case WM_NOTIFY: {
            auto* header = reinterpret_cast<NMHDR*>(lparam);
            if (header->idFrom == ID_LIST && header->code == LVN_ITEMCHANGING) {
                auto* info = reinterpret_cast<NMLISTVIEW*>(lparam);
                const bool selecting = info->iItem >= 0
                        && (info->uChanged & LVIF_STATE) != 0
                        && (info->uNewState & LVIS_SELECTED) != 0
                        && (info->uOldState & LVIS_SELECTED) == 0;
                if (!updatingUi_ && selecting && !commitDetail()) {
                    return TRUE;
                }
                return 0;
            }
            if (header->idFrom == ID_LIST && header->code == LVN_ITEMCHANGED) {
                auto* info = reinterpret_cast<NMLISTVIEW*>(lparam);
                const bool selected = info->iItem >= 0
                        && (info->uChanged & LVIF_STATE) != 0
                        && (info->uNewState & LVIS_SELECTED) != 0;
                if (!updatingUi_ && selected) {
                    currentIndex_ = info->iItem;
                    updateDetail();
                }
                return 0;
            }
            break;
        }
        case WM_CTLCOLORSTATIC: {
            HDC dc = reinterpret_cast<HDC>(wparam);
            SetBkMode(dc, TRANSPARENT);
            if (reinterpret_cast<HWND>(lparam) == statusText_ && statusError_) {
                SetTextColor(dc, RGB(190, 0, 0));
            } else {
                SetTextColor(dc, GetSysColor(COLOR_WINDOWTEXT));
            }
            return reinterpret_cast<LRESULT>(GetSysColorBrush(COLOR_WINDOW));
        }
        case WM_CLOSE:
            if (!confirmDiscard()) {
                return 0;
            }
            commitDetail();
            saveSettings();
            DestroyWindow(hwnd_);
            return 0;
        case WM_DESTROY:
            PostQuitMessage(0);
            return 0;
        default:
            break;
    }
    return DefWindowProcW(hwnd_, message, wparam, lparam);
}

void AppWindow::createControls() {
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

    pathEdit_ = CreateWindowExW(
            WS_EX_CLIENTEDGE, L"EDIT", L"",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | ES_READONLY | ES_AUTOHSCROLL,
            0, 0, 0, 0, hwnd_, nullptr, instance_, nullptr
    );
    chooseButton_ = CreateWindowExW(
            0, L"BUTTON", L"选择目录",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | BS_PUSHBUTTON,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_CHOOSE), instance_, nullptr
    );
    reloadButton_ = CreateWindowExW(
            0, L"BUTTON", L"重新加载",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | BS_PUSHBUTTON,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_RELOAD), instance_, nullptr
    );
    saveButton_ = CreateWindowExW(
            0, L"BUTTON", L"保存",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | BS_PUSHBUTTON,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_SAVE), instance_, nullptr
    );

    listView_ = CreateWindowExW(
            WS_EX_CLIENTEDGE, WC_LISTVIEWW, L"",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | LVS_REPORT | LVS_SINGLESEL | LVS_SHOWSELALWAYS,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_LIST), instance_, nullptr
    );
    ListView_SetExtendedListViewStyle(
            listView_,
            LVS_EX_FULLROWSELECT | LVS_EX_GRIDLINES | LVS_EX_DOUBLEBUFFER
    );

    LVCOLUMNW column{};
    column.mask = LVCF_TEXT | LVCF_WIDTH | LVCF_SUBITEM;
    column.pszText = const_cast<wchar_t*>(L"维度 ID");
    column.cx = 320;
    ListView_InsertColumn(listView_, 0, &column);
    column.pszText = const_cast<wchar_t*>(L"启用");
    column.cx = 60;
    ListView_InsertColumn(listView_, 1, &column);
    column.pszText = const_cast<wchar_t*>(L"结构生成");
    column.cx = 80;
    ListView_InsertColumn(listView_, 2, &column);
    column.pszText = const_cast<wchar_t*>(L"生成器");
    column.cx = 200;
    ListView_InsertColumn(listView_, 3, &column);
    column.pszText = const_cast<wchar_t*>(L"维度类型");
    column.cx = 220;
    ListView_InsertColumn(listView_, 4, &column);
    column.pszText = const_cast<wchar_t*>(L"种子");
    column.cx = 140;
    ListView_InsertColumn(listView_, 5, &column);

    const auto createLabel = [this](HWND& target, const wchar_t* text) {
        target = CreateWindowExW(
                0, L"STATIC", text,
                WS_CHILD | WS_VISIBLE | SS_LEFT | SS_CENTERIMAGE,
                0, 0, 0, 0, hwnd_, nullptr, instance_, nullptr
        );
    };
    createLabel(idLabel_, L"维度 ID");
    createLabel(fileLabel_, L"文件");
    createLabel(seedLabel_, L"种子");
    createLabel(typeLabel_, L"维度类型");
    createLabel(generatorLabel_, L"生成器设置");
    createLabel(biomeLabel_, L"生物群系预设");

    const auto createReadOnly = [this](HWND& target) {
        target = CreateWindowExW(
                WS_EX_CLIENTEDGE, L"EDIT", L"",
                WS_CHILD | WS_VISIBLE | ES_READONLY | ES_AUTOHSCROLL,
                0, 0, 0, 0, hwnd_, nullptr, instance_, nullptr
        );
    };
    createReadOnly(idValue_);
    createReadOnly(fileValue_);

    enabledCheck_ = CreateWindowExW(
            0, L"BUTTON", L"启用",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | BS_AUTOCHECKBOX,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_ENABLED), instance_, nullptr
    );
    structuresCheck_ = CreateWindowExW(
            0, L"BUTTON", L"结构生成",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | BS_AUTOCHECKBOX,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_STRUCTURES), instance_, nullptr
    );

    const auto createEdit = [this](HWND& target, int id) {
        target = CreateWindowExW(
                WS_EX_CLIENTEDGE, L"EDIT", L"",
                WS_CHILD | WS_VISIBLE | WS_TABSTOP | ES_AUTOHSCROLL,
                0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(id), instance_, nullptr
        );
    };
    createEdit(seedEdit_, ID_SEED);
    createEdit(typeEdit_, ID_TYPE);
    createEdit(generatorEdit_, ID_GENERATOR);
    createEdit(biomeEdit_, ID_BIOME);

    newButton_ = CreateWindowExW(
            0, L"BUTTON", L"新建维度",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | BS_PUSHBUTTON,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_NEW), instance_, nullptr
    );
    statusText_ = CreateWindowExW(
            0, L"STATIC", L"",
            WS_CHILD | WS_VISIBLE | SS_LEFT | SS_CENTERIMAGE,
            0, 0, 0, 0, hwnd_, nullptr, instance_, nullptr
    );

    HWND controls[] = {
            pathEdit_, chooseButton_, reloadButton_, saveButton_, listView_,
            idLabel_, idValue_, fileLabel_, fileValue_, enabledCheck_, structuresCheck_,
            seedLabel_, seedEdit_, typeLabel_, typeEdit_, generatorLabel_, generatorEdit_,
            biomeLabel_, biomeEdit_, newButton_, statusText_,
    };
    for (HWND control : controls) {
        applyFont(control);
    }
    layoutControls();
}

void AppWindow::applyFont(HWND control) {
    if (control != nullptr) {
        SendMessageW(control, WM_SETFONT, reinterpret_cast<WPARAM>(font_), TRUE);
    }
}

void AppWindow::layoutControls() {
    RECT client{};
    GetClientRect(hwnd_, &client);
    const int width = client.right - client.left;
    const int height = client.bottom - client.top;
    if (width <= 0 || height <= 0) {
        return;
    }

    const int saveX = width - kMargin - kButtonWidth;
    const int reloadX = saveX - 8 - kButtonWidth;
    const int chooseX = reloadX - 8 - kButtonWidth;
    const int pathWidth = std::max(100, chooseX - 8 - kMargin);

    MoveWindow(pathEdit_, kMargin, kMargin, pathWidth, kRowHeight, TRUE);
    MoveWindow(chooseButton_, chooseX, kMargin, kButtonWidth, kRowHeight, TRUE);
    MoveWindow(reloadButton_, reloadX, kMargin, kButtonWidth, kRowHeight, TRUE);
    MoveWindow(saveButton_, saveX, kMargin, kButtonWidth, kRowHeight, TRUE);

    const int listY = kMargin + kRowHeight + 10;
    const int statusY = height - 24;
    const int listHeight = std::max(140, statusY - 10 - kPanelHeight - 10 - listY);
    MoveWindow(listView_, kMargin, listY, width - 2 * kMargin, listHeight, TRUE);

    const int panelY = listY + listHeight + 10;
    const int labelWidth = 76;
    const int half = (width - 2 * kMargin) / 2;
    int y = panelY;

    MoveWindow(idLabel_, kMargin, y + 3, labelWidth, 20, TRUE);
    MoveWindow(idValue_, kMargin + labelWidth + 6, y, std::max(80, half - labelWidth - 12), 24, TRUE);
    MoveWindow(fileLabel_, kMargin + half, y + 3, 42, 20, TRUE);
    MoveWindow(fileValue_, kMargin + half + 48, y, std::max(60, half - 48), 24, TRUE);

    y += 30;
    MoveWindow(enabledCheck_, kMargin, y, 96, 24, TRUE);
    MoveWindow(structuresCheck_, kMargin + 104, y, 132, 24, TRUE);
    MoveWindow(seedLabel_, kMargin + 252, y + 3, 42, 20, TRUE);
    MoveWindow(seedEdit_, kMargin + 300, y, 240, 24, TRUE);

    y += 30;
    MoveWindow(typeLabel_, kMargin, y + 3, labelWidth, 20, TRUE);
    MoveWindow(typeEdit_, kMargin + labelWidth + 6, y, width - 2 * kMargin - labelWidth - 6, 24, TRUE);

    y += 30;
    MoveWindow(generatorLabel_, kMargin, y + 3, 90, 20, TRUE);
    MoveWindow(generatorEdit_, kMargin + 96, y, width - 2 * kMargin - 96, 24, TRUE);

    y += 30;
    MoveWindow(biomeLabel_, kMargin, y + 3, 90, 20, TRUE);
    MoveWindow(biomeEdit_, kMargin + 96, y, width - 2 * kMargin - 96, 24, TRUE);

    y += 34;
    MoveWindow(newButton_, kMargin, y, 100, 26, TRUE);
    MoveWindow(statusText_, kMargin, statusY, width - 2 * kMargin, 20, TRUE);
}

void AppWindow::loadSettings() {
    wchar_t appData[MAX_PATH]{};
    const DWORD length = GetEnvironmentVariableW(L"APPDATA", appData, MAX_PATH);
    if (length == 0 || length >= MAX_PATH) {
        setStatus(L"找不到 APPDATA，无法保存设置", true);
        return;
    }

    settingsFile_ = std::filesystem::path(appData) / "DimensionManagementUI" / "settings.ini";
    wchar_t buffer[32768]{};
    GetPrivateProfileStringW(
            L"ui",
            L"root",
            L"",
            buffer,
            static_cast<DWORD>(sizeof(buffer) / sizeof(buffer[0])),
            settingsFile_.c_str()
    );

    std::filesystem::path root(buffer);
    if (root.empty()) {
        root = std::filesystem::path(appData) / ".minecraft" / "config" / "dimension-management";
    }

    setText(pathEdit_, root.wstring());
    std::error_code error;
    if (std::filesystem::is_directory(root, error)) {
        loadStore();
    } else {
        setStatus(L"请选择 dimension-management 配置目录", false);
    }
}

void AppWindow::saveSettings() {
    if (settingsFile_.empty()) {
        return;
    }
    std::error_code error;
    std::filesystem::create_directories(settingsFile_.parent_path(), error);
    const std::wstring root = getText(pathEdit_);
    WritePrivateProfileStringW(L"ui", L"root", root.c_str(), settingsFile_.c_str());
}

void AppWindow::chooseRootFolder() {
    if (!confirmDiscard()) {
        return;
    }

    BROWSEINFOW browse{};
    browse.hwndOwner = hwnd_;
    browse.lpszTitle = L"选择 dimension-management 配置目录或世界目录";
    browse.ulFlags = BIF_RETURNONLYFSDIRS | BIF_NEWDIALOGSTYLE;
    PIDLIST_ABSOLUTE item = SHBrowseForFolderW(&browse);
    if (item == nullptr) {
        return;
    }

    wchar_t selected[MAX_PATH]{};
    if (SHGetPathFromIDListW(item, selected)) {
        std::filesystem::path root(selected);
        const std::filesystem::path nested = root / "dimension-management";
        std::error_code error;
        if (std::filesystem::is_directory(nested, error)) {
            root = nested;
        }
        setText(pathEdit_, root.wstring());
        saveSettings();
        loadStore();
    }
    CoTaskMemFree(item);
}

void AppWindow::loadStore() {
    const std::wstring rootText = getText(pathEdit_);
    if (rootText.empty()) {
        store_.reset();
        populateList();
        setStatus(L"请选择 dimension-management 配置目录", true);
        return;
    }

    store_ = std::make_unique<ConfigStore>(std::filesystem::path(rootText));
    const bool loaded = store_->load();
    populateList();
    updateTitle();
    dirty_ = false;

    if (!loaded) {
        const std::wstring error = utf8ToWide(store_->lastError());
        setStatus(L"读取失败：" + error, true);
        MessageBoxW(hwnd_, error.c_str(), L"读取失败", MB_OK | MB_ICONERROR);
        return;
    }
    if (!store_->lastError().empty()) {
        setStatus(L"加载有警告：" + utf8ToWide(store_->lastError()), false);
        return;
    }
    setStatus(L"已加载 " + numberText(store_->dimensions().size()) + L" 个维度", false);
}

void AppWindow::populateList() {
    if (listView_ == nullptr) {
        return;
    }

    updatingUi_ = true;
    ListView_DeleteAllItems(listView_);
    currentIndex_ = -1;

    if (store_ != nullptr) {
        int row = 0;
        for (const DimensionEntry& entry : store_->dimensions()) {
            const std::wstring id = utf8ToWide(entry.id);
            LVITEMW item{};
            item.mask = LVIF_TEXT;
            item.iItem = row;
            item.pszText = const_cast<wchar_t*>(id.c_str());
            SendMessageW(listView_, LVM_INSERTITEMW, 0, reinterpret_cast<LPARAM>(&item));

            setSubItem(listView_, row, 1, boolField(entry.config, "enabled", true) ? L"是" : L"否");
            setSubItem(listView_, row, 2, entry.structures ? L"是" : L"否");
            setSubItem(listView_, row, 3, utf8ToWide(generatorText(entry.config)));
            setSubItem(listView_, row, 4, utf8ToWide(dimensionTypeText(entry.config)));
            setSubItem(listView_, row, 5, utf8ToWide(seedText(entry.config)));
            ++row;
        }
    }

    const int count = ListView_GetItemCount(listView_);
    if (count > 0) {
        ListView_SetItemState(
                listView_,
                0,
                LVIS_SELECTED | LVIS_FOCUSED,
                LVIS_SELECTED | LVIS_FOCUSED
        );
        currentIndex_ = 0;
    }
    updatingUi_ = false;
    updateDetail();
}

void AppWindow::updateDetail() {
    const DimensionEntry* entry = currentEntry();
    updatingUi_ = true;
    currentHasGeneratorSettings_ = false;
    currentHasBiomePreset_ = false;

    if (entry == nullptr) {
        setText(idValue_, L"");
        setText(fileValue_, L"");
        setText(seedEdit_, L"");
        setText(typeEdit_, L"");
        setText(generatorEdit_, L"");
        setText(biomeEdit_, L"");
        SendMessageW(enabledCheck_, BM_SETCHECK, BST_UNCHECKED, 0);
        SendMessageW(structuresCheck_, BM_SETCHECK, BST_UNCHECKED, 0);
        for (HWND control : {enabledCheck_, seedEdit_, typeEdit_, generatorEdit_, biomeEdit_, structuresCheck_}) {
            EnableWindow(control, FALSE);
        }
        updatingUi_ = false;
        return;
    }

    const bool hasFile = !entry->file.empty();
    setText(idValue_, utf8ToWide(entry->id));
    setText(fileValue_, hasFile ? entry->file.wstring() : std::wstring(L"(仅 worldgen.json)"));
    SendMessageW(enabledCheck_, BM_SETCHECK, boolField(entry->config, "enabled", true) ? BST_CHECKED : BST_UNCHECKED, 0);
    SendMessageW(structuresCheck_, BM_SETCHECK, entry->structures ? BST_CHECKED : BST_UNCHECKED, 0);
    setText(seedEdit_, utf8ToWide(seedText(entry->config)));

    const json* type = member(entry->config, "dimension_type");
    std::string mode;
    std::string typeValue;
    if (type != nullptr && type->is_object()) {
        mode = stringField(*type, "mode");
        if (mode == "existing") {
            typeValue = stringField(*type, "id");
        } else if (mode == "preset") {
            typeValue = stringField(*type, "preset");
        } else {
            typeValue = mode;
        }
    }
    setText(typeEdit_, utf8ToWide(typeValue));

    const json* generator = member(entry->config, "generator");
    if (generator != nullptr && generator->is_object()) {
        const json* settings = member(*generator, "settings");
        if (settings != nullptr && settings->is_string()) {
            currentHasGeneratorSettings_ = true;
            setText(generatorEdit_, utf8ToWide(settings->get<std::string>()));
        } else {
            setText(generatorEdit_, utf8ToWide(stringField(*generator, "type", "-")));
        }

        const json* biomeSource = member(*generator, "biome_source");
        if (biomeSource != nullptr && biomeSource->is_object()) {
            const json* preset = member(*biomeSource, "preset");
            if (preset != nullptr && preset->is_string()) {
                currentHasBiomePreset_ = true;
                setText(biomeEdit_, utf8ToWide(preset->get<std::string>()));
            }
        }
    } else {
        setText(generatorEdit_, L"");
    }
    if (!currentHasBiomePreset_) {
        setText(biomeEdit_, L"");
    }

    EnableWindow(enabledCheck_, hasFile);
    EnableWindow(seedEdit_, hasFile);
    EnableWindow(typeEdit_, hasFile && (mode == "existing" || mode == "preset"));
    EnableWindow(generatorEdit_, hasFile && currentHasGeneratorSettings_);
    EnableWindow(biomeEdit_, hasFile && currentHasBiomePreset_);
    EnableWindow(structuresCheck_, TRUE);
    updatingUi_ = false;
}

bool AppWindow::commitDetail() {
    DimensionEntry* entry = currentEntry();
    if (entry == nullptr) {
        return true;
    }

    entry->structures = SendMessageW(structuresCheck_, BM_GETCHECK, 0, 0) == BST_CHECKED;
    if (entry->file.empty()) {
        return true;
    }

    json& config = entry->config;
    config["enabled"] = SendMessageW(enabledCheck_, BM_GETCHECK, 0, 0) == BST_CHECKED;

    const std::wstring seed = trim(getText(seedEdit_));
    if (seed.empty()) {
        config["seed"] = nullptr;
    } else {
        config["seed"] = wideToUtf8(seed);
    }

    const std::wstring type = trim(getText(typeEdit_));
    if (!type.empty()) {
        json* typeObject = nullptr;
        const auto typeIt = config.find("dimension_type");
        if (typeIt != config.end() && typeIt->is_object()) {
            typeObject = &*typeIt;
        } else {
            config["dimension_type"] = json::object();
            typeObject = &config["dimension_type"];
            (*typeObject)["mode"] = "existing";
        }
        const std::string mode = stringField(*typeObject, "mode");
        if (mode == "existing") {
            (*typeObject)["id"] = wideToUtf8(type);
        } else if (mode == "preset") {
            (*typeObject)["preset"] = wideToUtf8(type);
        }
    }

    if (currentHasGeneratorSettings_ && config.contains("generator") && config["generator"].is_object()) {
        const std::wstring settings = trim(getText(generatorEdit_));
        if (!settings.empty()) {
            config["generator"]["settings"] = wideToUtf8(settings);
        }
    }

    if (currentHasBiomePreset_ && config.contains("generator") && config["generator"].is_object()) {
        json& generator = config["generator"];
        if (generator.contains("biome_source") && generator["biome_source"].is_object()) {
            const std::wstring preset = trim(getText(biomeEdit_));
            if (!preset.empty()) {
                generator["biome_source"]["preset"] = wideToUtf8(preset);
            }
        }
    }
    return true;
}

void AppWindow::selectById(const std::string& id) {
    if (store_ == nullptr) {
        return;
    }
    const auto& dimensions = store_->dimensions();
    for (int index = 0; index < static_cast<int>(dimensions.size()); ++index) {
        if (dimensions[static_cast<size_t>(index)].id != id) {
            continue;
        }
        updatingUi_ = true;
        ListView_SetItemState(
                listView_,
                index,
                LVIS_SELECTED | LVIS_FOCUSED,
                LVIS_SELECTED | LVIS_FOCUSED
        );
        ListView_EnsureVisible(listView_, index, FALSE);
        currentIndex_ = index;
        updatingUi_ = false;
        updateDetail();
        return;
    }
}

void AppWindow::onSave() {
    if (store_ == nullptr) {
        setStatus(L"请选择配置目录", true);
        return;
    }
    if (!commitDetail()) {
        return;
    }

    const DimensionEntry* entry = currentEntry();
    const std::string selectedId = entry == nullptr ? std::string() : entry->id;
    if (!store_->save()) {
        const std::wstring error = utf8ToWide(store_->lastError());
        setStatus(L"保存失败：" + error, true);
        MessageBoxW(hwnd_, error.c_str(), L"保存失败", MB_OK | MB_ICONERROR);
        dirty_ = true;
        return;
    }

    dirty_ = false;
    populateList();
    if (!selectedId.empty()) {
        selectById(selectedId);
    }
    setStatus(L"已保存", false);
}

void AppWindow::onReload() {
    if (!confirmDiscard()) {
        return;
    }
    loadStore();
}

void AppWindow::onNewDimension() {
    if (store_ == nullptr) {
        setStatus(L"请选择配置目录", true);
        return;
    }
    if (!commitDetail()) {
        return;
    }

    const std::string id = store_->nextDimensionId();
    std::string error;
    if (!store_->addDimension(id, error)) {
        const std::wstring wideError = utf8ToWide(error);
        setStatus(L"新建失败：" + wideError, true);
        MessageBoxW(hwnd_, wideError.c_str(), L"新建失败", MB_OK | MB_ICONERROR);
        return;
    }

    dirty_ = true;
    populateList();
    selectById(id);
    setStatus(L"已创建 " + utf8ToWide(id) + L"，修改后点保存", false);
}

void AppWindow::updateTitle() {
    std::wstring title = L"Dimension Management UI";
    if (store_ != nullptr) {
        title += L" - " + store_->root().wstring();
    }
    SetWindowTextW(hwnd_, title.c_str());
}

void AppWindow::setStatus(const std::wstring& text, bool error) {
    statusError_ = error;
    setText(statusText_, text);
    InvalidateRect(statusText_, nullptr, TRUE);
}

bool AppWindow::confirmDiscard() {
    if (!dirty_) {
        return true;
    }
    return MessageBoxW(
            hwnd_,
            L"有未保存的修改，继续会丢失，确定吗？",
            L"未保存",
            MB_YESNO | MB_ICONWARNING
    ) == IDYES;
}

const DimensionEntry* AppWindow::currentEntry() const {
    if (store_ == nullptr || currentIndex_ < 0) {
        return nullptr;
    }
    const auto& dimensions = store_->dimensions();
    if (currentIndex_ >= static_cast<int>(dimensions.size())) {
        return nullptr;
    }
    return &dimensions[static_cast<size_t>(currentIndex_)];
}

DimensionEntry* AppWindow::currentEntry() {
    if (store_ == nullptr || currentIndex_ < 0) {
        return nullptr;
    }
    auto& dimensions = store_->dimensions();
    if (currentIndex_ >= static_cast<int>(dimensions.size())) {
        return nullptr;
    }
    return &dimensions[static_cast<size_t>(currentIndex_)];
}

} // namespace dmui
