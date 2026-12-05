#include "GeneratorWindow.h"

#include <windows.h>
#include <commctrl.h>

#include <algorithm>
#include <sstream>

#include "Utf8.h"

namespace dmui {
namespace {

constexpr wchar_t kWindowClass[] = L"DimensionGeneratorWindow";

enum ControlId : int {
    ID_OK = 3001,
    ID_CANCEL = 3002,
    ID_TYPE_COMBO = 3003,
    ID_ADD_LAYER = 3004,
    ID_DELETE_LAYER = 3005,
    ID_LAYER_LIST = 3006,
    ID_JSON_EDIT = 3007,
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

std::string trimUtf8(const std::wstring& text) {
    return wideToUtf8(trim(text));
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

void setSubItem(HWND list, int row, int column, const std::wstring& text) {
    std::wstring copy = text;
    LVITEMW item{};
    item.iSubItem = column;
    item.pszText = copy.data();
    SendMessageW(list, LVM_SETITEMTEXTW, static_cast<WPARAM>(row), reinterpret_cast<LPARAM>(&item));
}

std::string nestedString(const json& object, const char* first, const char* second) {
    if (!object.is_object()) {
        return {};
    }
    const auto firstIt = object.find(first);
    if (firstIt == object.end() || !firstIt->is_object()) {
        return {};
    }
    const auto secondIt = firstIt->find(second);
    if (secondIt == firstIt->end() || !secondIt->is_string()) {
        return {};
    }
    return secondIt->get<std::string>();
}

} // namespace

GeneratorWindow::GeneratorWindow(
        HWND parent,
        const ServerEnvironment& environment,
        ConfigStore::json& generator
) : parent_(parent),
    environment_(environment),
    result_(generator),
    original_(generator.is_object() ? generator : ConfigStore::json::object()) {
}

bool GeneratorWindow::edit(
        HWND parent,
        const ServerEnvironment& environment,
        ConfigStore::json& generator
) {
    GeneratorWindow window(parent, environment, generator);
    return window.run();
}

bool GeneratorWindow::run() {
    HINSTANCE instance = GetModuleHandleW(nullptr);
    WNDCLASSEXW windowClass{};
    windowClass.cbSize = sizeof(windowClass);
    windowClass.style = CS_HREDRAW | CS_VREDRAW;
    windowClass.lpfnWndProc = &GeneratorWindow::windowProc;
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
    const int width = 860;
    const int height = 720;
    const int x = parentRect.left + (parentRect.right - parentRect.left - width) / 2;
    const int y = parentRect.top + (parentRect.bottom - parentRect.top - height) / 2;

    running_ = true;
    hwnd_ = CreateWindowExW(
            WS_EX_DLGMODALFRAME | WS_EX_TOOLWINDOW,
            kWindowClass,
            L"生成器",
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

LRESULT CALLBACK GeneratorWindow::windowProc(HWND hwnd, UINT message, WPARAM wparam, LPARAM lparam) {
    GeneratorWindow* self = reinterpret_cast<GeneratorWindow*>(GetWindowLongPtrW(hwnd, GWLP_USERDATA));
    if (message == WM_NCCREATE) {
        auto* create = reinterpret_cast<CREATESTRUCTW*>(lparam);
        self = static_cast<GeneratorWindow*>(create->lpCreateParams);
        SetWindowLongPtrW(hwnd, GWLP_USERDATA, reinterpret_cast<LONG_PTR>(self));
        self->hwnd_ = hwnd;
    }
    if (self != nullptr) {
        return self->handleMessage(message, wparam, lparam);
    }
    return DefWindowProcW(hwnd, message, wparam, lparam);
}

LRESULT GeneratorWindow::handleMessage(UINT message, WPARAM wparam, LPARAM lparam) {
    switch (message) {
        case WM_CREATE:
            createControls();
            return 0;
        case WM_COMMAND: {
            const int id = LOWORD(wparam);
            const int code = HIWORD(wparam);
            switch (id) {
                case ID_OK:
                    if (code == BN_CLICKED && applyValues()) {
                        complete(true);
                    }
                    break;
                case ID_CANCEL:
                    if (code == BN_CLICKED) {
                        complete(false);
                    }
                    break;
                case ID_TYPE_COMBO:
                    if (code == CBN_SELCHANGE) {
                        onTypeChanged();
                    }
                    break;
                case ID_ADD_LAYER:
                    if (code == BN_CLICKED) {
                        onAddLayer();
                    }
                    break;
                case ID_DELETE_LAYER:
                    if (code == BN_CLICKED) {
                        onDeleteLayer();
                    }
                    break;
                case ID_JSON_EDIT:
                    if (code == EN_CHANGE && !updatingUi_) {
                        jsonDirty_ = true;
                    }
                    break;
                default:
                    break;
            }
            return 0;
        }
        case WM_NOTIFY: {
            auto* header = reinterpret_cast<NMHDR*>(lparam);
            if (header->idFrom == ID_LAYER_LIST && header->code == LVN_ITEMCHANGED) {
                onLayerSelected();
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

void GeneratorWindow::createControls() {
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
    const auto combo = [this](HWND& target, int id, bool editable) {
        target = CreateWindowExW(
                WS_EX_CLIENTEDGE, L"COMBOBOX", L"",
                WS_CHILD | WS_VISIBLE | WS_TABSTOP | WS_VSCROLL
                        | (editable ? CBS_DROPDOWN : CBS_DROPDOWNLIST),
                0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(id),
                GetModuleHandleW(nullptr), nullptr
        );
    };
    const auto edit = [this](HWND& target, int id, bool multiline = false) {
        DWORD style = WS_CHILD | WS_VISIBLE | WS_TABSTOP | ES_AUTOHSCROLL;
        if (multiline) {
            style = WS_CHILD | WS_VISIBLE | WS_TABSTOP
                    | ES_MULTILINE | ES_AUTOVSCROLL | ES_WANTRETURN | WS_VSCROLL;
        }
        target = CreateWindowExW(
                WS_EX_CLIENTEDGE, L"EDIT", L"",
                style,
                0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(id),
                GetModuleHandleW(nullptr), nullptr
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
    const auto check = [this](HWND& target, const wchar_t* text) {
        target = CreateWindowExW(
                0, L"BUTTON", text,
                WS_CHILD | WS_VISIBLE | WS_TABSTOP | BS_AUTOCHECKBOX,
                0, 0, 0, 0, hwnd_, nullptr, GetModuleHandleW(nullptr), nullptr
        );
    };

    label(typeLabel_, L"生成器类型");
    combo(typeCombo_, ID_TYPE_COMBO, false);
    label(noiseSettingsLabel_, L"噪声设置");
    combo(noiseSettingsCombo_, 0, true);
    label(noiseBiomeLabel_, L"生物群系预设");
    combo(noiseBiomeCombo_, 0, true);

    label(layerLabel_, L"Flat 层（从下到上）");
    layerList_ = CreateWindowExW(
            WS_EX_CLIENTEDGE, WC_LISTVIEWW, L"",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | LVS_REPORT | LVS_SINGLESEL | LVS_SHOWSELALWAYS,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_LAYER_LIST),
            GetModuleHandleW(nullptr), nullptr
    );
    ListView_SetExtendedListViewStyle(
            layerList_,
            LVS_EX_FULLROWSELECT | LVS_EX_GRIDLINES | LVS_EX_DOUBLEBUFFER
    );
    LVCOLUMNW column{};
    column.mask = LVCF_TEXT | LVCF_WIDTH | LVCF_SUBITEM;
    column.pszText = const_cast<wchar_t*>(L"方块 ID");
    column.cx = 300;
    ListView_InsertColumn(layerList_, 0, &column);
    column.pszText = const_cast<wchar_t*>(L"高度");
    column.cx = 100;
    ListView_InsertColumn(layerList_, 1, &column);
    label(layerBlockLabel_, L"方块 ID");
    edit(layerBlockEdit_, 0);
    label(layerHeightLabel_, L"高度");
    edit(layerHeightEdit_, 0);
    button(addLayerButton_, L"添加/更新", ID_ADD_LAYER);
    button(deleteLayerButton_, L"删除", ID_DELETE_LAYER);
    label(flatBiomeLabel_, L"群系");
    edit(flatBiomeEdit_, 0);
    check(structuresCheck_, L"结构");
    check(lakesCheck_, L"湖泊");
    check(featuresCheck_, L"特征");
    label(debugHint_, L"Debug 生成器只使用 type=minecraft:debug，没有其它设置。");

    label(jsonLabel_, L"高级 JSON（编辑后会直接使用，覆盖上面的字段）");
    edit(jsonEdit_, ID_JSON_EDIT, true);

    button(okButton_, L"确定", ID_OK);
    button(cancelButton_, L"取消", ID_CANCEL);

    HWND controls[] = {
            typeLabel_, typeCombo_, noiseSettingsLabel_, noiseSettingsCombo_,
            noiseBiomeLabel_, noiseBiomeCombo_, layerLabel_, layerList_,
            layerBlockLabel_, layerBlockEdit_, layerHeightLabel_, layerHeightEdit_,
            addLayerButton_, deleteLayerButton_, flatBiomeLabel_, flatBiomeEdit_,
            structuresCheck_, lakesCheck_, featuresCheck_, debugHint_,
            jsonLabel_, jsonEdit_, okButton_, cancelButton_,
    };
    for (HWND control : controls) {
        SendMessageW(control, WM_SETFONT, reinterpret_cast<WPARAM>(font_), TRUE);
    }

    populateCombo(
            typeCombo_,
            {"minecraft:noise", "minecraft:flat", "minecraft:debug", "custom"},
            "minecraft:noise"
    );
    std::vector<std::string> noiseSettings = environment_.noiseSettings;
    if (noiseSettings.empty()) {
        noiseSettings.push_back("minecraft:overworld");
    }
    std::vector<std::string> biomePresets = environment_.biomePresets;
    if (biomePresets.empty()) {
        biomePresets.push_back("minecraft:overworld");
    }
    populateCombo(noiseSettingsCombo_, noiseSettings, noiseSettings.front());
    populateCombo(noiseBiomeCombo_, biomePresets, biomePresets.front());

    layoutControls();
    loadValues();
}

void GeneratorWindow::layoutControls() {
    RECT client{};
    GetClientRect(hwnd_, &client);
    const int width = client.right;
    const int height = client.bottom;
    const int left = 16;
    int y = 16;

    MoveWindow(typeLabel_, left, y + 3, 90, 20, TRUE);
    MoveWindow(typeCombo_, left + 96, y, 220, 120, TRUE);
    y += 40;

    MoveWindow(noiseSettingsLabel_, left, y + 3, 90, 20, TRUE);
    MoveWindow(noiseSettingsCombo_, left + 96, y, 320, 200, TRUE);
    y += 30;
    MoveWindow(noiseBiomeLabel_, left, y + 3, 90, 20, TRUE);
    MoveWindow(noiseBiomeCombo_, left + 96, y, 320, 200, TRUE);

    const int flatTop = 96;
    MoveWindow(layerLabel_, left, flatTop, 300, 20, TRUE);
    MoveWindow(layerList_, left, flatTop + 22, 520, 210, TRUE);
    MoveWindow(layerBlockLabel_, left, flatTop + 242, 60, 20, TRUE);
    MoveWindow(layerBlockEdit_, left + 64, flatTop + 240, 260, 24, TRUE);
    MoveWindow(layerHeightLabel_, left + 332, flatTop + 242, 40, 20, TRUE);
    MoveWindow(layerHeightEdit_, left + 376, flatTop + 240, 60, 24, TRUE);
    MoveWindow(addLayerButton_, left, flatTop + 270, 100, 26, TRUE);
    MoveWindow(deleteLayerButton_, left + 108, flatTop + 270, 80, 26, TRUE);
    MoveWindow(flatBiomeLabel_, left, flatTop + 304, 40, 20, TRUE);
    MoveWindow(flatBiomeEdit_, left + 44, flatTop + 302, 240, 24, TRUE);
    MoveWindow(structuresCheck_, left + 300, flatTop + 302, 80, 24, TRUE);
    MoveWindow(lakesCheck_, left + 384, flatTop + 302, 60, 24, TRUE);
    MoveWindow(featuresCheck_, left + 448, flatTop + 302, 60, 24, TRUE);
    MoveWindow(debugHint_, left, flatTop + 30, 600, 24, TRUE);

    const int jsonY = 440;
    MoveWindow(jsonLabel_, left, jsonY, width - 32, 20, TRUE);
    MoveWindow(jsonEdit_, left, jsonY + 22, width - 32, 170, TRUE);

    MoveWindow(okButton_, width - 220, height - 38, 96, 28, TRUE);
    MoveWindow(cancelButton_, width - 116, height - 38, 96, 28, TRUE);
}

void GeneratorWindow::loadValues() {
    updatingUi_ = true;
    std::string type;
    const auto typeIt = original_.find("type");
    if (typeIt != original_.end() && typeIt->is_string()) {
        type = typeIt->get<std::string>();
    }
    if (type != "minecraft:noise" && type != "minecraft:flat" && type != "minecraft:debug") {
        type = "custom";
    }
    selectCombo(typeCombo_, utf8ToWide(type));

    std::string noiseSettings;
    std::string noiseBiome;
    if (type == "minecraft:noise") {
        const auto settingsIt = original_.find("settings");
        if (settingsIt != original_.end() && settingsIt->is_string()) {
            noiseSettings = settingsIt->get<std::string>();
        }
        noiseBiome = nestedString(original_, "biome_source", "preset");
    }
    if (noiseSettings.empty() && !environment_.noiseSettings.empty()) {
        noiseSettings = environment_.noiseSettings.front();
    }
    if (noiseBiome.empty() && !environment_.biomePresets.empty()) {
        noiseBiome = environment_.biomePresets.front();
    }
    setText(noiseSettingsCombo_, utf8ToWide(noiseSettings));
    setText(noiseBiomeCombo_, utf8ToWide(noiseBiome));

    layers_.clear();
    std::string flatBiome;
    bool flatStructures = true;
    bool flatLakes = false;
    bool flatFeatures = false;
    if (type == "minecraft:flat") {
        const auto settingsIt = original_.find("settings");
        if (settingsIt != original_.end() && settingsIt->is_object()) {
            const json& settings = *settingsIt;
            const auto layersIt = settings.find("layers");
            if (layersIt != settings.end() && layersIt->is_array()) {
                for (const auto& layer : *layersIt) {
                    if (!layer.is_object()) {
                        continue;
                    }
                    Layer entry;
                    const auto blockIt = layer.find("block");
                    if (blockIt != layer.end() && blockIt->is_string()) {
                        entry.block = blockIt->get<std::string>();
                    }
                    const auto heightIt = layer.find("height");
                    if (heightIt != layer.end() && heightIt->is_number_integer()) {
                        entry.height = heightIt->get<int>();
                    }
                    if (!entry.block.empty()) {
                        layers_.push_back(std::move(entry));
                    }
                }
            }
            const auto biomeIt = settings.find("biome");
            if (biomeIt != settings.end() && biomeIt->is_string()) {
                flatBiome = biomeIt->get<std::string>();
            }
            if (const auto it = settings.find("structures");
                    it != settings.end() && it->is_boolean()) {
                flatStructures = it->get<bool>();
            }
            if (const auto it = settings.find("lakes");
                    it != settings.end() && it->is_boolean()) {
                flatLakes = it->get<bool>();
            }
            if (const auto it = settings.find("features");
                    it != settings.end() && it->is_boolean()) {
                flatFeatures = it->get<bool>();
            }
        }
    }
    if (layers_.empty()) {
        layers_.push_back({"minecraft:bedrock", 1});
        layers_.push_back({"minecraft:dirt", 2});
        layers_.push_back({"minecraft:grass_block", 1});
    }
    setText(flatBiomeEdit_, utf8ToWide(flatBiome));
    SendMessageW(structuresCheck_, BM_SETCHECK, flatStructures ? BST_CHECKED : BST_UNCHECKED, 0);
    SendMessageW(lakesCheck_, BM_SETCHECK, flatLakes ? BST_CHECKED : BST_UNCHECKED, 0);
    SendMessageW(featuresCheck_, BM_SETCHECK, flatFeatures ? BST_CHECKED : BST_UNCHECKED, 0);
    refreshLayers();

    setText(jsonEdit_, utf8ToWide(original_.dump(2)));
    jsonDirty_ = false;
    updatingUi_ = false;
    updateGroupVisibility();
}

void GeneratorWindow::refreshLayers() {
    ListView_DeleteAllItems(layerList_);
    for (int index = 0; index < static_cast<int>(layers_.size()); index++) {
        const Layer& layer = layers_[static_cast<size_t>(index)];
        const std::wstring block = utf8ToWide(layer.block);
        LVITEMW item{};
        item.mask = LVIF_TEXT;
        item.iItem = index;
        item.pszText = const_cast<wchar_t*>(block.c_str());
        SendMessageW(layerList_, LVM_INSERTITEMW, 0, reinterpret_cast<LPARAM>(&item));
        setSubItem(layerList_, index, 1, std::to_wstring(layer.height));
    }
}

void GeneratorWindow::onLayerSelected() {
    const int row = ListView_GetNextItem(layerList_, -1, LVNI_SELECTED);
    if (row < 0 || row >= static_cast<int>(layers_.size())) {
        return;
    }
    const Layer& layer = layers_[static_cast<size_t>(row)];
    setText(layerBlockEdit_, utf8ToWide(layer.block));
    setText(layerHeightEdit_, std::to_wstring(layer.height));
}

void GeneratorWindow::onAddLayer() {
    const std::string block = trimUtf8(getText(layerBlockEdit_));
    if (block.empty()) {
        MessageBoxW(hwnd_, L"方块 ID 不能为空", L"Flat 层", MB_OK | MB_ICONWARNING);
        return;
    }
    int height;
    try {
        height = std::stoi(trim(getText(layerHeightEdit_)));
    } catch (const std::exception&) {
        MessageBoxW(hwnd_, L"高度必须是正整数", L"Flat 层", MB_OK | MB_ICONWARNING);
        return;
    }
    if (height <= 0) {
        MessageBoxW(hwnd_, L"高度必须是正整数", L"Flat 层", MB_OK | MB_ICONWARNING);
        return;
    }

    const int selected = ListView_GetNextItem(layerList_, -1, LVNI_SELECTED);
    if (selected >= 0 && selected < static_cast<int>(layers_.size())) {
        layers_[static_cast<size_t>(selected)] = Layer{block, height};
    } else {
        layers_.push_back(Layer{block, height});
    }
    refreshLayers();
    jsonDirty_ = false;
}

void GeneratorWindow::onDeleteLayer() {
    const int selected = ListView_GetNextItem(layerList_, -1, LVNI_SELECTED);
    if (selected < 0 || selected >= static_cast<int>(layers_.size())) {
        return;
    }
    layers_.erase(layers_.begin() + selected);
    refreshLayers();
    setText(layerBlockEdit_, L"");
    setText(layerHeightEdit_, L"");
    jsonDirty_ = false;
}

std::string GeneratorWindow::selectedType() const {
    return comboValue(typeCombo_);
}

void GeneratorWindow::onTypeChanged() {
    if (updatingUi_) {
        return;
    }
    const std::string type = selectedType();
    if (type != "custom") {
        if (type == "minecraft:flat" && layers_.empty()) {
            layers_.push_back({"minecraft:bedrock", 1});
            layers_.push_back({"minecraft:dirt", 2});
            layers_.push_back({"minecraft:grass_block", 1});
            refreshLayers();
        }
        regenerateJson();
    }
    updateGroupVisibility();
}

void GeneratorWindow::updateGroupVisibility() {
    const std::string type = selectedType();
    const bool noise = type == "minecraft:noise";
    const bool flat = type == "minecraft:flat";
    const bool debug = type == "minecraft:debug";
    const bool custom = type == "custom";

    ShowWindow(noiseSettingsLabel_, noise ? SW_SHOW : SW_HIDE);
    ShowWindow(noiseSettingsCombo_, noise ? SW_SHOW : SW_HIDE);
    ShowWindow(noiseBiomeLabel_, noise ? SW_SHOW : SW_HIDE);
    ShowWindow(noiseBiomeCombo_, noise ? SW_SHOW : SW_HIDE);

    for (HWND control : {
            layerLabel_, layerList_, layerBlockLabel_, layerBlockEdit_,
            layerHeightLabel_, layerHeightEdit_, addLayerButton_, deleteLayerButton_,
            flatBiomeLabel_, flatBiomeEdit_, structuresCheck_, lakesCheck_, featuresCheck_,
    }) {
        ShowWindow(control, flat ? SW_SHOW : SW_HIDE);
    }
    ShowWindow(debugHint_, debug ? SW_SHOW : SW_HIDE);
    ShowWindow(jsonLabel_, SW_SHOW);
    ShowWindow(jsonEdit_, SW_SHOW);
}

void GeneratorWindow::regenerateJson() {
    const std::string type = selectedType();
    json generated = json::object();
    if (type == "minecraft:noise") {
        generated["type"] = "minecraft:noise";
        const std::string settings = trimUtf8(getText(noiseSettingsCombo_));
        if (!settings.empty()) {
            generated["settings"] = settings;
        }
        const std::string biome = trimUtf8(getText(noiseBiomeCombo_));
        if (!biome.empty()) {
            json biomeSource = json::object();
            biomeSource["type"] = "minecraft:multi_noise";
            biomeSource["preset"] = biome;
            generated["biome_source"] = biomeSource;
        }
    } else if (type == "minecraft:flat") {
        generated["type"] = "minecraft:flat";
        json settings = json::object();
        json layers = json::array();
        for (const Layer& layer : layers_) {
            json entry = json::object();
            entry["block"] = layer.block;
            entry["height"] = layer.height;
            layers.push_back(entry);
        }
        settings["layers"] = layers;
        const std::string biome = trimUtf8(getText(flatBiomeEdit_));
        if (!biome.empty()) {
            settings["biome"] = biome;
        }
        settings["structures"] = SendMessageW(structuresCheck_, BM_GETCHECK, 0, 0) == BST_CHECKED;
        settings["lakes"] = SendMessageW(lakesCheck_, BM_GETCHECK, 0, 0) == BST_CHECKED;
        settings["features"] = SendMessageW(featuresCheck_, BM_GETCHECK, 0, 0) == BST_CHECKED;
        generated["settings"] = settings;
    } else if (type == "minecraft:debug") {
        generated["type"] = "minecraft:debug";
    } else {
        return;
    }

    updatingUi_ = true;
    setText(jsonEdit_, utf8ToWide(generated.dump(2)));
    updatingUi_ = false;
    jsonDirty_ = false;
}

bool GeneratorWindow::parseJsonEditor(json& out) {
    try {
        out = json::parse(wideToUtf8(getText(jsonEdit_)));
    } catch (const std::exception& exception) {
        MessageBoxW(
                hwnd_,
                (L"JSON 解析失败: " + utf8ToWide(exception.what())).c_str(),
                L"生成器",
                MB_OK | MB_ICONWARNING
        );
        return false;
    }
    if (!out.is_object() || !out.contains("type") || !out["type"].is_string()) {
        MessageBoxW(hwnd_, L"生成器 JSON 必须包含字符串 type", L"生成器", MB_OK | MB_ICONWARNING);
        return false;
    }
    return true;
}

bool GeneratorWindow::applyValues() {
    if (selectedType() == "custom" || jsonDirty_) {
        json parsed;
        if (!parseJsonEditor(parsed)) {
            return false;
        }
        result_ = parsed;
        return true;
    }

    if (selectedType() == "minecraft:flat" && layers_.empty()) {
        MessageBoxW(hwnd_, L"Flat 生成器至少需要一层", L"生成器", MB_OK | MB_ICONWARNING);
        return false;
    }
    regenerateJson();
    json parsed;
    if (!parseJsonEditor(parsed)) {
        return false;
    }
    result_ = parsed;
    return true;
}

void GeneratorWindow::complete(bool accepted) {
    accepted_ = accepted;
    if (hwnd_ != nullptr) {
        DestroyWindow(hwnd_);
    }
}

} // namespace dmui
