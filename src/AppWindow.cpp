#include "AppWindow.h"

#include <windows.h>
#include <commctrl.h>
#include <commdlg.h>

#include <algorithm>
#include <sstream>
#include <string_view>

#include "ContentWindow.h"
#include "GeneratorWindow.h"
#include "PlayerScanWindow.h"
#include "RulesWindow.h"
#include "TravelWindow.h"
#include "Utf8.h"

namespace dmui {
namespace {

constexpr wchar_t kWindowClass[] = L"DimensionManagementUI";
constexpr int kMargin = 12;
constexpr int kRowHeight = 26;
constexpr int kButtonWidth = 96;
constexpr int kPanelHeightSimple = 166;
constexpr int kPanelHeightAdvanced = 474;

enum ControlId : int {
    ID_CHOOSE = 1001,
    ID_RELOAD = 1002,
    ID_SAVE = 1003,
    ID_LIST = 1004,
    ID_ENABLED = 1005,
    ID_STRUCTURES = 1006,
    ID_SEED = 1007,
    ID_NEW = 1008,
    ID_DELETE = 1009,
    ID_ENVIRONMENT = 1010,
    ID_ID = 1011,
    ID_SOURCE = 1012,
    ID_TYPE_MODE = 1013,
    ID_TYPE = 1014,
    ID_GENERATOR = 1015,
    ID_BIOME = 1016,
    ID_RULES = 1017,
    ID_WORLD_PRESET = 1018,
    ID_GENERATOR_EDIT = 1019,
    ID_CONTENT = 1020,
    ID_WORLD_TYPE = 1021,
    ID_GAME_MODE = 1022,
    ID_ADVANCED = 1023,
    ID_DIMENSION_TYPE = 1024,
    ID_PLAYER_SCAN = 1025,
    ID_TRAVEL = 1026,
};

using json = ConfigStore::json;

const char* const kWorldTypePresets[] = {
        "minecraft:normal",
        "minecraft:flat",
        "minecraft:amplified",
        "minecraft:large_biomes",
        "minecraft:single_biome_surface",
        "minecraft:debug_all_block_states",
        ""
};
const wchar_t* const kWorldTypeLabels[] = {
        L"正常", L"超平坦", L"放大化", L"大型生物群系", L"单一生物群系", L"调试", L"自定义"
};
const char* const kGameModes[] = {"", "survival", "creative", "adventure", "spectator"};
const wchar_t* const kGameModeLabels[] = {L"继承", L"生存", L"创造", L"冒险", L"观察"};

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

std::string stringValue(const json& object, const char* key, const std::string& fallback) {
    if (!object.is_object()) {
        return fallback;
    }
    const auto it = object.find(key);
    if (it == object.end() || !it->is_string()) {
        return fallback;
    }
    return it->get<std::string>();
}

std::wstring join(const std::vector<std::string>& values, size_t limit) {
    std::wstring result;
    for (size_t i = 0; i < values.size() && i < limit; ++i) {
        if (i > 0) {
            result += L", ";
        }
        result += utf8ToWide(values[i]);
    }
    if (values.size() > limit) {
        result += L", ...";
    }
    return result;
}

std::string generatorDisplay(const DimensionEntry& entry) {
    const std::string settings = entry.generatorSettings();
    if (!settings.empty()) {
        return settings;
    }
    const std::string type = entry.generatorType();
    return type.empty() ? "-" : type;
}

std::string typeDisplay(const DimensionEntry& entry) {
    const std::string mode = entry.typeMode();
    const std::string value = entry.typeValue();
    return value.empty() ? mode : mode + ":" + value;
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
            1280,
            820,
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
            info->ptMinTrackSize.x = 1080;
            info->ptMinTrackSize.y = 760;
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
                        chooseProfileFile();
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
                case ID_DELETE:
                    if (code == BN_CLICKED) {
                        onDeleteDimension();
                    }
                    break;
                case ID_ENVIRONMENT:
                    if (code == BN_CLICKED) {
                        showEnvironment();
                    }
                    break;
                case ID_RULES:
                    if (code == BN_CLICKED) {
                        onEditRules();
                    }
                    break;
                case ID_CONTENT:
                    if (code == BN_CLICKED) {
                        onEditContent();
                    }
                    break;
                case ID_PLAYER_SCAN:
                    if (code == BN_CLICKED) {
                        onEditPlayerScan();
                    }
                    break;
                case ID_TRAVEL:
                    if (code == BN_CLICKED) {
                        onEditTravel();
                    }
                    break;
                case ID_WORLD_TYPE:
                    if (code == CBN_SELCHANGE) {
                        applyWorldType();
                    }
                    break;
                case ID_GAME_MODE:
                    if (code == CBN_SELCHANGE) {
                        applyGameMode();
                    }
                    break;
                case ID_DIMENSION_TYPE:
                    if (code == CBN_SELCHANGE) {
                        applyDimensionType();
                    }
                    break;
                case ID_ADVANCED:
                    if (code == BN_CLICKED) {
                        advancedVisible_ =
                                SendMessageW(advancedCheck_, BM_GETCHECK, 0, 0) == BST_CHECKED;
                        if (!advancedVisible_ && SendMessageW(worldTypeCombo_, CB_GETCURSEL, 0, 0) == 6) {
                            SendMessageW(worldTypeCombo_, CB_SETCURSEL, 0, 0);
                            applyWorldType();
                        }
                        layoutControls();
                    }
                    break;
                case ID_GENERATOR_EDIT:
                    if (code == BN_CLICKED) {
                        onEditGenerator();
                    }
                    break;
                case ID_ENABLED:
                case ID_STRUCTURES:
                    if (code == BN_CLICKED) {
                        dirty_ = true;
                        commitDetail();
                    }
                    break;
                case ID_ID:
                case ID_SEED:
                    if (code == EN_CHANGE) {
                        dirty_ = true;
                    } else if (code == EN_KILLFOCUS) {
                        commitDetail();
                    }
                    break;
                case ID_SOURCE:
                    if (code == CBN_SELCHANGE) {
                        dirty_ = true;
                        commitDetail();
                        updateDetail();
                    }
                    break;
                case ID_TYPE_MODE:
                    if (code == CBN_SELCHANGE) {
                        dirty_ = true;
                        commitDetail();
                        updateDetail();
                    }
                    break;
                case ID_TYPE:
                case ID_WORLD_PRESET:
                case ID_GENERATOR:
                case ID_BIOME:
                    if (code == CBN_EDITCHANGE || code == CBN_SELCHANGE) {
                        dirty_ = true;
                    }
                    if (code == CBN_SELCHANGE || code == CBN_KILLFOCUS) {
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
            0, L"BUTTON", L"打开文件",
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
    column.cx = 300;
    ListView_InsertColumn(listView_, 0, &column);
    column.pszText = const_cast<wchar_t*>(L"来源");
    column.cx = 80;
    ListView_InsertColumn(listView_, 1, &column);
    column.pszText = const_cast<wchar_t*>(L"启用");
    column.cx = 60;
    ListView_InsertColumn(listView_, 2, &column);
    column.pszText = const_cast<wchar_t*>(L"结构");
    column.cx = 60;
    ListView_InsertColumn(listView_, 3, &column);
    column.pszText = const_cast<wchar_t*>(L"生成器");
    column.cx = 180;
    ListView_InsertColumn(listView_, 4, &column);
    column.pszText = const_cast<wchar_t*>(L"维度类型");
    column.cx = 200;
    ListView_InsertColumn(listView_, 5, &column);
    column.pszText = const_cast<wchar_t*>(L"种子");
    column.cx = 120;
    ListView_InsertColumn(listView_, 6, &column);

    const auto createLabel = [this](HWND& target, const wchar_t* text) {
        target = CreateWindowExW(
                0, L"STATIC", text,
                WS_CHILD | WS_VISIBLE | SS_LEFT | SS_CENTERIMAGE,
                0, 0, 0, 0, hwnd_, nullptr, instance_, nullptr
        );
    };
    createLabel(idLabel_, L"维度 ID");
    createLabel(sourceLabel_, L"来源");
    createLabel(seedLabel_, L"种子");
    createLabel(worldTypeLabel_, L"世界类型");
    createLabel(dimensionTypeLabel_, L"维度类型");
    createLabel(gameModeLabel_, L"游戏模式");
    createLabel(typeModeLabel_, L"类型模式");
    createLabel(typeLabel_, L"维度类型");
    createLabel(worldPresetLabel_, L"世界预设");
    createLabel(generatorLabel_, L"生成器设置");
    createLabel(biomeLabel_, L"生物群系预设");

    idEdit_ = CreateWindowExW(
            WS_EX_CLIENTEDGE, L"EDIT", L"",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | ES_AUTOHSCROLL,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_ID), instance_, nullptr
    );
    sourceCombo_ = CreateWindowExW(
            WS_EX_CLIENTEDGE, L"COMBOBOX", L"",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | CBS_DROPDOWNLIST | WS_VSCROLL,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_SOURCE), instance_, nullptr
    );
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
    seedEdit_ = CreateWindowExW(
            WS_EX_CLIENTEDGE, L"EDIT", L"",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | ES_AUTOHSCROLL,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_SEED), instance_, nullptr
    );
    worldTypeCombo_ = CreateWindowExW(
            WS_EX_CLIENTEDGE, L"COMBOBOX", L"",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | CBS_DROPDOWNLIST | WS_VSCROLL,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_WORLD_TYPE), instance_, nullptr
    );
    dimensionTypeCombo_ = CreateWindowExW(
            WS_EX_CLIENTEDGE, L"COMBOBOX", L"",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | CBS_DROPDOWNLIST | WS_VSCROLL,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_DIMENSION_TYPE), instance_, nullptr
    );
    gameModeCombo_ = CreateWindowExW(
            WS_EX_CLIENTEDGE, L"COMBOBOX", L"",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | CBS_DROPDOWNLIST | WS_VSCROLL,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_GAME_MODE), instance_, nullptr
    );
    advancedCheck_ = CreateWindowExW(
            0, L"BUTTON", L"高级选项",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | BS_AUTOCHECKBOX,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_ADVANCED), instance_, nullptr
    );
    typeModeCombo_ = CreateWindowExW(
            WS_EX_CLIENTEDGE, L"COMBOBOX", L"",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | CBS_DROPDOWNLIST | WS_VSCROLL,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_TYPE_MODE), instance_, nullptr
    );
    typeCombo_ = CreateWindowExW(
            WS_EX_CLIENTEDGE, L"COMBOBOX", L"",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | CBS_DROPDOWN | WS_VSCROLL,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_TYPE), instance_, nullptr
    );
    worldPresetCombo_ = CreateWindowExW(
            WS_EX_CLIENTEDGE, L"COMBOBOX", L"",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | CBS_DROPDOWN | WS_VSCROLL,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_WORLD_PRESET), instance_, nullptr
    );
    generatorCombo_ = CreateWindowExW(
            WS_EX_CLIENTEDGE, L"COMBOBOX", L"",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | CBS_DROPDOWN | WS_VSCROLL,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_GENERATOR), instance_, nullptr
    );
    generatorButton_ = CreateWindowExW(
            0, L"BUTTON", L"生成器…",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | BS_PUSHBUTTON,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_GENERATOR_EDIT), instance_, nullptr
    );
    biomeCombo_ = CreateWindowExW(
            WS_EX_CLIENTEDGE, L"COMBOBOX", L"",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | CBS_DROPDOWN | WS_VSCROLL,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_BIOME), instance_, nullptr
    );

    newButton_ = CreateWindowExW(
            0, L"BUTTON", L"新建维度",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | BS_PUSHBUTTON,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_NEW), instance_, nullptr
    );
    deleteButton_ = CreateWindowExW(
            0, L"BUTTON", L"删除维度",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | BS_PUSHBUTTON,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_DELETE), instance_, nullptr
    );
    environmentButton_ = CreateWindowExW(
            0, L"BUTTON", L"环境信息",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | BS_PUSHBUTTON,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_ENVIRONMENT), instance_, nullptr
    );
    rulesButton_ = CreateWindowExW(
            0, L"BUTTON", L"规则/难度",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | BS_PUSHBUTTON,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_RULES), instance_, nullptr
    );
    contentButton_ = CreateWindowExW(
            0, L"BUTTON", L"内容策略",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | BS_PUSHBUTTON,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_CONTENT), instance_, nullptr
    );
    travelButton_ = CreateWindowExW(
            0, L"BUTTON", L"传送",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | BS_PUSHBUTTON,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_TRAVEL), instance_, nullptr
    );
    scanButton_ = CreateWindowExW(
            0, L"BUTTON", L"玩家扫描",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | BS_PUSHBUTTON,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_PLAYER_SCAN), instance_, nullptr
    );
    statusText_ = CreateWindowExW(
            0, L"STATIC", L"",
            WS_CHILD | WS_VISIBLE | SS_LEFT | SS_CENTERIMAGE,
            0, 0, 0, 0, hwnd_, nullptr, instance_, nullptr
    );

    HWND controls[] = {
            pathEdit_, chooseButton_, reloadButton_, saveButton_, listView_,
            idLabel_, idEdit_, sourceLabel_, sourceCombo_, enabledCheck_, structuresCheck_,
            worldTypeLabel_, worldTypeCombo_, dimensionTypeLabel_, dimensionTypeCombo_,
            gameModeLabel_, gameModeCombo_, advancedCheck_,
            seedLabel_, seedEdit_, typeModeLabel_, typeModeCombo_, typeLabel_, typeCombo_,
            worldPresetLabel_, worldPresetCombo_,
            generatorLabel_, generatorCombo_, generatorButton_, biomeLabel_, biomeCombo_,
            newButton_, deleteButton_, environmentButton_, rulesButton_, contentButton_, travelButton_, scanButton_, statusText_,
    };
    for (HWND control : controls) {
        applyFont(control);
    }

    populateCombo(sourceCombo_, {"managed", "existing"}, "managed");
    populateCombo(typeModeCombo_, {"existing", "preset"}, "existing");
    for (const wchar_t* label : kWorldTypeLabels) {
        SendMessageW(worldTypeCombo_, CB_ADDSTRING, 0, reinterpret_cast<LPARAM>(label));
    }
    for (const wchar_t* label : kGameModeLabels) {
        SendMessageW(gameModeCombo_, CB_ADDSTRING, 0, reinterpret_cast<LPARAM>(label));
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
    const int panelHeight = advancedVisible_ ? kPanelHeightAdvanced : kPanelHeightSimple;
    const int listHeight = std::max(140, statusY - 10 - panelHeight - 10 - listY);
    MoveWindow(listView_, kMargin, listY, width - 2 * kMargin, listHeight, TRUE);

    const int panelY = listY + listHeight + 10;
    const int labelWidth = 76;
    const int half = (width - 2 * kMargin) / 2;
    int y = panelY;

    MoveWindow(idLabel_, kMargin, y + 3, labelWidth, 20, TRUE);
    if (advancedVisible_) {
        MoveWindow(idEdit_, kMargin + labelWidth + 6, y, std::max(80, half - labelWidth - 12), 24, TRUE);
        MoveWindow(sourceLabel_, kMargin + half, y + 3, 42, 20, TRUE);
        MoveWindow(sourceCombo_, kMargin + half + 48, y, std::max(80, half - 48), 160, TRUE);
    } else {
        MoveWindow(idEdit_, kMargin + labelWidth + 6, y, width - 2 * kMargin - labelWidth - 6, 24, TRUE);
    }

    y += 30;
    MoveWindow(enabledCheck_, kMargin, y, 96, 24, TRUE);
    MoveWindow(structuresCheck_, kMargin + 104, y, 132, 24, TRUE);
    MoveWindow(seedLabel_, kMargin + 252, y + 3, 42, 20, TRUE);
    MoveWindow(seedEdit_, kMargin + 300, y, 220, 24, TRUE);
    MoveWindow(worldTypeLabel_, kMargin + 536, y + 3, 64, 20, TRUE);
    MoveWindow(worldTypeCombo_, kMargin + 604, y, 150, 200, TRUE);

    y += 30;
    MoveWindow(dimensionTypeLabel_, kMargin, y + 3, 64, 20, TRUE);
    MoveWindow(dimensionTypeCombo_, kMargin + 68, y, 220, 200, TRUE);
    MoveWindow(gameModeLabel_, kMargin + 304, y + 3, 64, 20, TRUE);
    MoveWindow(gameModeCombo_, kMargin + 372, y, 100, 200, TRUE);
    MoveWindow(advancedCheck_, kMargin + 492, y, 100, 24, TRUE);

    if (advancedVisible_) {
        y += 30;
        MoveWindow(typeModeLabel_, kMargin, y + 3, labelWidth, 20, TRUE);
        MoveWindow(typeModeCombo_, kMargin + labelWidth + 6, y, 120, 160, TRUE);
        MoveWindow(typeLabel_, kMargin + 216, y + 3, labelWidth, 20, TRUE);
        MoveWindow(typeCombo_, kMargin + 216 + labelWidth + 6, y, width - 2 * kMargin - 216 - labelWidth - 6, 200, TRUE);

        y += 30;
        MoveWindow(worldPresetLabel_, kMargin, y + 3, 90, 20, TRUE);
        MoveWindow(worldPresetCombo_, kMargin + 96, y, width - 2 * kMargin - 96, 200, TRUE);

        y += 30;
        MoveWindow(generatorLabel_, kMargin, y + 3, 90, 20, TRUE);
        MoveWindow(generatorCombo_, kMargin + 96, y, width - 2 * kMargin - 96 - 108, 200, TRUE);
        MoveWindow(generatorButton_, width - kMargin - 100, y, 100, 24, TRUE);

        y += 30;
        MoveWindow(biomeLabel_, kMargin, y + 3, 90, 20, TRUE);
        MoveWindow(biomeCombo_, kMargin + 96, y, width - 2 * kMargin - 96, 200, TRUE);
    }

    y += 34;
    MoveWindow(newButton_, kMargin, y, 100, 26, TRUE);
    MoveWindow(deleteButton_, kMargin + 108, y, 100, 26, TRUE);
    MoveWindow(environmentButton_, kMargin + 216, y, 100, 26, TRUE);
    MoveWindow(rulesButton_, kMargin + 324, y, 100, 26, TRUE);
    MoveWindow(contentButton_, kMargin + 432, y, 100, 26, TRUE);
    MoveWindow(travelButton_, kMargin + 540, y, 100, 26, TRUE);
    MoveWindow(scanButton_, kMargin + 648, y, 100, 26, TRUE);

    MoveWindow(statusText_, kMargin, statusY, width - 2 * kMargin, 20, TRUE);

    const int advancedShow = advancedVisible_ ? SW_SHOW : SW_HIDE;
    for (HWND control : {
            typeModeLabel_, typeModeCombo_, typeLabel_, typeCombo_,
            worldPresetLabel_, worldPresetCombo_,
            generatorLabel_, generatorCombo_, generatorButton_,
            biomeLabel_, biomeCombo_,
    }) {
        ShowWindow(control, advancedShow);
    }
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
            L"file",
            L"",
            buffer,
            static_cast<DWORD>(sizeof(buffer) / sizeof(buffer[0])),
            settingsFile_.c_str()
    );

    std::filesystem::path file(buffer);
    if (file.empty()) {
        file = std::filesystem::path(appData)
                / ".minecraft"
                / "config"
                / "dimension-management"
                / "runtime-dimensions.json";
    }

    setText(pathEdit_, file.wstring());
    std::error_code error;
    if (std::filesystem::is_regular_file(file, error)) {
        loadStore();
    } else {
        setStatus(L"请先让服务端生成 runtime-dimensions.json，再点打开文件", false);
    }
}

void AppWindow::saveSettings() {
    if (settingsFile_.empty()) {
        return;
    }
    std::error_code error;
    std::filesystem::create_directories(settingsFile_.parent_path(), error);
    const std::wstring file = getText(pathEdit_);
    WritePrivateProfileStringW(L"ui", L"file", file.c_str(), settingsFile_.c_str());
}

void AppWindow::chooseProfileFile() {
    if (!confirmDiscard()) {
        return;
    }

    wchar_t buffer[32768]{};
    const std::wstring current = getText(pathEdit_);
    if (!current.empty()) {
        lstrcpynW(buffer, current.c_str(), 32768);
    }

    OPENFILENAMEW dialog{};
    dialog.lStructSize = sizeof(dialog);
    dialog.hwndOwner = hwnd_;
    dialog.lpstrFilter = L"运行时维度配置\0runtime-dimensions.json\0JSON 文件\0*.json\0所有文件\0*.*\0\0";
    dialog.lpstrFile = buffer;
    dialog.nMaxFile = 32768;
    dialog.lpstrTitle = L"打开 runtime-dimensions.json";
    dialog.lpstrDefExt = L"json";
    dialog.Flags = OFN_FILEMUSTEXIST | OFN_PATHMUSTEXIST | OFN_NOCHANGEDIR;
    if (!GetOpenFileNameW(&dialog)) {
        return;
    }

    setText(pathEdit_, buffer);
    saveSettings();
    loadStore();
}

void AppWindow::loadStore() {
    const std::wstring fileText = getText(pathEdit_);
    if (fileText.empty()) {
        store_.reset();
        populateList();
        setStatus(L"请选择 runtime-dimensions.json", true);
        return;
    }

    store_ = std::make_unique<ConfigStore>(std::filesystem::path(fileText));
    const bool loaded = store_->load();
    if (loaded) {
        const ServerEnvironment& environment = store_->environment();
        populateCombo(generatorCombo_, environment.noiseSettings, "");
        populateCombo(biomeCombo_, environment.biomePresets, "");
        populateCombo(typeCombo_, environment.dimensionTypes, "");
        populateCombo(dimensionTypeCombo_, environment.dimensionTypes, "minecraft:overworld");
        populateCombo(worldPresetCombo_, environment.worldPresets, "");
    }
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

void AppWindow::populateCombo(
        HWND combo,
        const std::vector<std::string>& values,
        const std::string& current
) {
    if (combo == nullptr) {
        return;
    }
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

void AppWindow::refreshTypeCombo() {
    const std::string mode = wideToUtf8(getText(typeModeCombo_));
    std::vector<std::string> values;
    if (store_ != nullptr && (mode == "existing" || mode == "preset")) {
        values = store_->environment().dimensionTypes;
    }
    const DimensionEntry* entry = currentEntry();
    const std::string current = entry == nullptr ? std::string() : entry->typeValue();
    populateCombo(typeCombo_, values, mode == "raw" ? std::string() : current);
    EnableWindow(typeCombo_, mode != "raw");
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
            const std::wstring id = utf8ToWide(entry.id());
            LVITEMW item{};
            item.mask = LVIF_TEXT;
            item.iItem = row;
            item.pszText = const_cast<wchar_t*>(id.c_str());
            SendMessageW(listView_, LVM_INSERTITEMW, 0, reinterpret_cast<LPARAM>(&item));

            setSubItem(listView_, row, 1, utf8ToWide(entry.source()));
            setSubItem(listView_, row, 2, entry.enabled() ? L"是" : L"否");
            setSubItem(listView_, row, 3, entry.structures ? L"是" : L"否");
            setSubItem(listView_, row, 4, utf8ToWide(generatorDisplay(entry)));
            setSubItem(listView_, row, 5, utf8ToWide(typeDisplay(entry)));
            setSubItem(listView_, row, 6, utf8ToWide(entry.seed()));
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

    if (entry == nullptr) {
        setText(idEdit_, L"");
        setText(seedEdit_, L"");
        setText(typeCombo_, L"");
        setText(worldPresetCombo_, L"");
        setText(generatorCombo_, L"");
        setText(biomeCombo_, L"");
        SendMessageW(enabledCheck_, BM_SETCHECK, BST_UNCHECKED, 0);
        SendMessageW(structuresCheck_, BM_SETCHECK, BST_UNCHECKED, 0);
        SendMessageW(worldTypeCombo_, CB_SETCURSEL, 0, 0);
        SendMessageW(gameModeCombo_, CB_SETCURSEL, 0, 0);
        SendMessageW(advancedCheck_, BM_SETCHECK, BST_UNCHECKED, 0);
        selectCombo(sourceCombo_, L"managed");
        selectCombo(typeModeCombo_, L"existing");
        for (HWND control : {
                idEdit_, sourceCombo_, enabledCheck_, structuresCheck_, seedEdit_,
                worldTypeCombo_, gameModeCombo_, advancedCheck_,
                typeModeCombo_, typeCombo_, worldPresetCombo_, generatorCombo_,
                generatorButton_, biomeCombo_, deleteButton_,
        }) {
            EnableWindow(control, FALSE);
        }
        updateAdvancedVisibility();
        updatingUi_ = false;
        return;
    }

    setText(idEdit_, utf8ToWide(entry->id()));
    selectCombo(sourceCombo_, utf8ToWide(entry->source()));
    SendMessageW(enabledCheck_, BM_SETCHECK, entry->enabled() ? BST_CHECKED : BST_UNCHECKED, 0);
    SendMessageW(structuresCheck_, BM_SETCHECK, entry->structures ? BST_CHECKED : BST_UNCHECKED, 0);
    setText(seedEdit_, utf8ToWide(entry->seed()));

    int worldType = 6;
    const std::string preset = entry->worldPreset();
    if (!entry->hasGenerator()) {
        for (int index = 0; index < 6; ++index) {
            if (preset == kWorldTypePresets[index]) {
                worldType = index;
                break;
            }
        }
        if (worldType == 6 && preset.empty()) {
            worldType = 0;
        }
    }
    SendMessageW(worldTypeCombo_, CB_SETCURSEL, worldType, 0);
    selectCombo(dimensionTypeCombo_, utf8ToWide(entry->typeValue()));
    const auto rulesIt = entry->config.find("rules");
    int gameMode = 0;
    if (rulesIt != entry->config.end() && rulesIt->is_object()) {
        const std::string value = stringValue(*rulesIt, "game_mode", "");
        for (int index = 1; index < 5; ++index) {
            if (value == kGameModes[index]) {
                gameMode = index;
                break;
            }
        }
    }
    SendMessageW(gameModeCombo_, CB_SETCURSEL, gameMode, 0);
    SendMessageW(advancedCheck_, BM_SETCHECK, advancedVisible_ ? BST_CHECKED : BST_UNCHECKED, 0);

    std::vector<std::string> modes = {"existing", "preset"};
    const auto typeIt = entry->config.find("dimension_type");
    if (typeIt != entry->config.end()
            && typeIt->is_object()
            && typeIt->contains("raw")
            && (*typeIt)["raw"].is_object()) {
        modes.push_back("raw");
    }
    populateCombo(typeModeCombo_, modes, entry->typeMode());
    refreshTypeCombo();
    populateCombo(worldPresetCombo_, store_->environment().worldPresets, entry->worldPreset());
    populateCombo(generatorCombo_, store_->environment().noiseSettings, entry->generatorSettings());
    populateCombo(biomeCombo_, store_->environment().biomePresets, entry->biomePreset());

    const bool managed = entry->source() == "managed";
    const bool noiseGenerator = entry->generatorType() == "minecraft:noise";
    EnableWindow(idEdit_, TRUE);
    EnableWindow(sourceCombo_, TRUE);
    EnableWindow(enabledCheck_, TRUE);
    EnableWindow(structuresCheck_, TRUE);
    EnableWindow(worldTypeCombo_, managed);
    EnableWindow(dimensionTypeCombo_, managed);
    EnableWindow(gameModeCombo_, TRUE);
    EnableWindow(advancedCheck_, managed);
    EnableWindow(seedEdit_, managed);
    EnableWindow(typeModeCombo_, managed);
    EnableWindow(typeCombo_, managed && entry->typeMode() != "raw");
    EnableWindow(worldPresetCombo_, managed);
    EnableWindow(generatorCombo_, managed && noiseGenerator);
    EnableWindow(generatorButton_, managed);
    EnableWindow(biomeCombo_, managed && noiseGenerator);
    EnableWindow(deleteButton_, TRUE);
    updateAdvancedVisibility();
    updatingUi_ = false;
}

void AppWindow::updateAdvancedVisibility() {
    const int show = advancedVisible_ ? SW_SHOW : SW_HIDE;
    for (HWND control : {
            sourceLabel_, sourceCombo_, enabledCheck_,
            typeModeLabel_, typeModeCombo_, typeLabel_, typeCombo_,
            worldPresetLabel_, worldPresetCombo_,
            generatorLabel_, generatorCombo_, generatorButton_,
            biomeLabel_, biomeCombo_,
    }) {
        ShowWindow(control, show);
    }
    layoutControls();
}

void AppWindow::applyWorldType() {
    DimensionEntry* entry = currentEntry();
    if (entry == nullptr || updatingUi_) {
        return;
    }
    const int index = static_cast<int>(SendMessageW(worldTypeCombo_, CB_GETCURSEL, 0, 0));
    if (index < 0) {
        return;
    }
    if (index >= 6) {
        advancedVisible_ = true;
        SendMessageW(advancedCheck_, BM_SETCHECK, BST_CHECKED, 0);
        updateAdvancedVisibility();
        return;
    }
    advancedVisible_ = false;
    SendMessageW(advancedCheck_, BM_SETCHECK, BST_UNCHECKED, 0);
    entry->config["world_preset"] = kWorldTypePresets[index];
    // 简单世界类型只留 preset，避免显式 generator/维度类型把世界拼成全水
    entry->config.erase("generator");
    entry->config.erase("dimension_type");
    worldTypeDirty_ = false;
    dirty_ = true;
    updateAdvancedVisibility();
    setStatus(L"世界类型已切换，点保存写入文件", false);
}

void AppWindow::applyDimensionType() {
    DimensionEntry* entry = currentEntry();
    if (entry == nullptr || updatingUi_) {
        return;
    }
    const std::string id = wideToUtf8(getText(dimensionTypeCombo_));
    if (id.empty()) {
        return;
    }
    json type = json::object();
    type["mode"] = "existing";
    type["id"] = id;
    entry->config["dimension_type"] = type;
    dirty_ = true;
    setStatus(L"维度类型已更新，点保存写入文件", false);
}

void AppWindow::applyGameMode() {
    DimensionEntry* entry = currentEntry();
    if (entry == nullptr || updatingUi_) {
        return;
    }
    const int index = static_cast<int>(SendMessageW(gameModeCombo_, CB_GETCURSEL, 0, 0));
    if (index < 0) {
        return;
    }
    if (!entry->config.contains("rules") || !entry->config["rules"].is_object()) {
        entry->config["rules"] = json::object();
    }
    json& rules = entry->config["rules"];
    if (index == 0) {
        rules.erase("game_mode");
    } else {
        rules["game_mode"] = kGameModes[index];
    }
    if (rules.empty()) {
        entry->config.erase("rules");
    }
    dirty_ = true;
    setStatus(L"游戏模式已更新，点保存写入文件", false);
}

bool AppWindow::commitDetail() {
    DimensionEntry* entry = currentEntry();
    if (entry == nullptr || updatingUi_) {
        return true;
    }

    const std::wstring idText = trim(getText(idEdit_));
    const std::string id = wideToUtf8(idText);
    if (!ConfigStore::isValidId(id)) {
        setStatus(L"维度 ID 必须是小写 namespace:path，不能包含 ..", true);
        return false;
    }
    if (store_ != nullptr) {
        const auto& dimensions = store_->dimensions();
        for (size_t index = 0; index < dimensions.size(); ++index) {
            if (static_cast<int>(index) != currentIndex_ && dimensions[index].id() == id) {
                setStatus(L"重复维度 ID：" + utf8ToWide(id), true);
                return false;
            }
        }
    }

    entry->config["id"] = id;
    entry->structures = SendMessageW(structuresCheck_, BM_GETCHECK, 0, 0) == BST_CHECKED;
    entry->config["structures"] = entry->structures;
    entry->config["enabled"] = SendMessageW(enabledCheck_, BM_GETCHECK, 0, 0) == BST_CHECKED;
    entry->config["source"] = wideToUtf8(getText(sourceCombo_));

    const std::wstring seed = trim(getText(seedEdit_));
    if (seed.empty()) {
        entry->config["seed"] = nullptr;
    } else {
        entry->config["seed"] = wideToUtf8(seed);
    }

    if (advancedVisible_) {
    const std::wstring worldPreset = trim(getText(worldPresetCombo_));
    if (worldPreset.empty()) {
        entry->config.erase("world_preset");
    } else {
        entry->config["world_preset"] = wideToUtf8(worldPreset);
    }

    const std::string mode = wideToUtf8(getText(typeModeCombo_));
    const std::string typeValue = wideToUtf8(trim(getText(typeCombo_)));
    if (!entry->config.contains("dimension_type") || !entry->config["dimension_type"].is_object()) {
        entry->config["dimension_type"] = json::object();
    }
    json& type = entry->config["dimension_type"];
    type["mode"] = mode;
    if (mode == "existing" && !typeValue.empty()) {
        type["id"] = typeValue;
        type.erase("preset");
        type.erase("raw");
    } else if (mode == "preset" && !typeValue.empty()) {
        type["preset"] = typeValue;
        type.erase("id");
        type.erase("raw");
    }

    if (entry->config["source"] == "managed") {
        const std::wstring settings = trim(getText(generatorCombo_));
        const std::wstring biome = trim(getText(biomeCombo_));
        if (!entry->config.contains("generator") || !entry->config["generator"].is_object()) {
            if (worldPreset.empty() && (!settings.empty() || !biome.empty())) {
                entry->config["generator"] = json::object();
            }
        }
        if (entry->config.contains("generator") && entry->config["generator"].is_object()) {
            json& generator = entry->config["generator"];
            std::string generatorType;
            const auto typeIt = generator.find("type");
            if (typeIt != generator.end() && typeIt->is_string()) {
                generatorType = typeIt->get<std::string>();
            }
            if (generatorType.empty() && worldPreset.empty()) {
                generator["type"] = "minecraft:noise";
                generatorType = "minecraft:noise";
            }
            if (generatorType == "minecraft:noise") {
                if (!settings.empty()) {
                    generator["settings"] = wideToUtf8(settings);
                }
                if (!biome.empty()) {
                    if (!generator.contains("biome_source") || !generator["biome_source"].is_object()) {
                        generator["biome_source"] = json::object();
                    }
                    json& biomeSource = generator["biome_source"];
                    if (!biomeSource.contains("type") || !biomeSource["type"].is_string()) {
                        biomeSource["type"] = "minecraft:multi_noise";
                    }
                    biomeSource["preset"] = wideToUtf8(biome);
                }
            }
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
        if (dimensions[static_cast<size_t>(index)].id() != id) {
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
        setStatus(L"请先打开 runtime-dimensions.json", true);
        return;
    }
    if (!commitDetail()) {
        return;
    }

    const DimensionEntry* entry = currentEntry();
    const std::string selectedId = entry == nullptr ? std::string() : entry->id();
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
        setStatus(L"请先打开 runtime-dimensions.json", true);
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

void AppWindow::onDeleteDimension() {
    if (store_ == nullptr || currentIndex_ < 0) {
        return;
    }
    const DimensionEntry* entry = currentEntry();
    if (entry == nullptr) {
        return;
    }
    const std::wstring id = utf8ToWide(entry->id());
    if (MessageBoxW(
            hwnd_,
            (L"删除维度 " + id + L"？保存后生效。").c_str(),
            L"删除维度",
            MB_YESNO | MB_ICONWARNING
    ) != IDYES) {
        return;
    }

    store_->removeDimension(static_cast<size_t>(currentIndex_));
    dirty_ = true;
    populateList();
    setStatus(L"已删除 " + id + L"，点保存写入文件", false);
}

void AppWindow::onEditRules() {
    if (store_ == nullptr || currentIndex_ < 0) {
        return;
    }
    if (!commitDetail()) {
        return;
    }
    DimensionEntry* entry = currentEntry();
    if (entry == nullptr) {
        return;
    }
    json rules = json::object();
    const auto rulesIt = entry->config.find("rules");
    if (rulesIt != entry->config.end() && rulesIt->is_object()) {
        rules = *rulesIt;
    }
    const std::string selectedId = entry->id();
    if (!RulesWindow::edit(hwnd_, store_->environment(), rules)) {
        return;
    }
    entry->config["rules"] = rules;
    dirty_ = true;
    populateList();
    selectById(selectedId);
    setStatus(L"规则已更新，点保存写入文件", false);
}

void AppWindow::onEditContent() {
    if (store_ == nullptr || currentIndex_ < 0) {
        return;
    }
    if (!commitDetail()) {
        return;
    }
    DimensionEntry* entry = currentEntry();
    if (entry == nullptr) {
        return;
    }
    json content = json::object();
    const auto contentIt = entry->config.find("content");
    if (contentIt != entry->config.end() && contentIt->is_object()) {
        content = *contentIt;
    }
    const std::string selectedId = entry->id();
    if (!ContentWindow::edit(hwnd_, store_->environment(), content)) {
        return;
    }
    entry->config["content"] = content;
    dirty_ = true;
    populateList();
    selectById(selectedId);
    setStatus(L"内容策略已更新，点保存写入文件", false);
}

void AppWindow::onEditTravel() {
    if (store_ == nullptr || currentIndex_ < 0) {
        return;
    }
    if (!commitDetail()) {
        return;
    }
    DimensionEntry* entry = currentEntry();
    if (entry == nullptr) {
        return;
    }
    json travel = json::object();
    const auto travelIt = entry->config.find("travel");
    if (travelIt != entry->config.end() && travelIt->is_object()) {
        travel = *travelIt;
    }
    const std::string selectedId = entry->id();
    if (!TravelWindow::edit(hwnd_, travel)) {
        return;
    }
    entry->config["travel"] = travel;
    dirty_ = true;
    populateList();
    selectById(selectedId);
    setStatus(L"传送开关已更新，点保存写入文件", false);
}

void AppWindow::onEditPlayerScan() {
    if (store_ == nullptr) {
        return;
    }
    if (!commitDetail()) {
        return;
    }
    if (!PlayerScanWindow::edit(hwnd_, *store_)) {
        return;
    }
    dirty_ = true;
    setStatus(L"玩家扫描豁免已更新，点保存写入文件", false);
}

void AppWindow::onEditGenerator() {
    if (store_ == nullptr || currentIndex_ < 0) {
        return;
    }
    if (!commitDetail()) {
        return;
    }
    DimensionEntry* entry = currentEntry();
    if (entry == nullptr) {
        return;
    }
    json generator = json::object();
    const auto generatorIt = entry->config.find("generator");
    if (generatorIt != entry->config.end() && generatorIt->is_object()) {
        generator = *generatorIt;
    }
    const std::string selectedId = entry->id();
    if (!GeneratorWindow::edit(hwnd_, store_->environment(), generator)) {
        return;
    }
    entry->config["generator"] = generator;
    dirty_ = true;
    populateList();
    selectById(selectedId);
    setStatus(L"生成器已更新，点保存写入文件", false);
}

void AppWindow::showEnvironment() {
    if (store_ == nullptr) {
        setStatus(L"请先打开 runtime-dimensions.json", true);
        return;
    }
    const ServerEnvironment& environment = store_->environment();
    std::wostringstream out;
    out << L"Minecraft: " << utf8ToWide(environment.minecraftVersion) << L"\n";
    out << L"NeoForge: " << utf8ToWide(environment.neoforgeVersion) << L"\n";
    out << L"模组: " << environment.mods.size() << L"\n";
    out << L"维度类型: " << environment.dimensionTypes.size() << L"\n";
    out << L"噪声设置: " << environment.noiseSettings.size() << L"\n";
    out << L"群系预设: " << environment.biomePresets.size() << L"\n";
    out << L"世界预设: " << environment.worldPresets.size() << L"\n";
    out << L"已有维度: " << environment.existingDimensions.size() << L"\n";
    out << L"游戏规则: " << environment.gamerules.size() << L"\n\n";
    out << L"维度类型列表:\n" << join(environment.dimensionTypes, 20) << L"\n\n";
    out << L"噪声设置列表:\n" << join(environment.noiseSettings, 20) << L"\n\n";
    out << L"群系预设列表:\n" << join(environment.biomePresets, 20) << L"\n\n";
    out << L"游戏规则列表:\n";
    for (size_t index = 0; index < environment.gamerules.size() && index < 20; ++index) {
        out << utf8ToWide(environment.gamerules[index].id)
            << L" (" << utf8ToWide(environment.gamerules[index].type) << L")\n";
    }
    if (environment.gamerules.size() > 20) {
        out << L"...\n";
    }
    out << L"\n模组列表:\n";
    for (size_t index = 0; index < environment.mods.size() && index < 40; ++index) {
        const ModEntry& mod = environment.mods[index];
        out << utf8ToWide(mod.id) << L" " << utf8ToWide(mod.version) << L"\n";
    }
    if (environment.mods.size() > 40) {
        out << L"...\n";
    }
    MessageBoxW(hwnd_, out.str().c_str(), L"服务端环境", MB_OK | MB_ICONINFORMATION);
}

void AppWindow::updateTitle() {
    std::wstring title = L"Dimension Management UI";
    if (store_ != nullptr) {
        title += L" - " + store_->file().wstring();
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
