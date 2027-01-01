#include "TravelWindow.h"

#include <windows.h>

namespace dmui {
namespace {

constexpr wchar_t kWindowClass[] = L"DimensionTravelWindow";

enum ControlId : int {
    ID_OK = 4001,
    ID_CANCEL = 4002,
};

bool readFlag(const ConfigStore::json& object, const char* key) {
    if (!object.is_object()) {
        return true;
    }
    const auto it = object.find(key);
    if (it == object.end() || !it->is_boolean()) {
        return true;
    }
    return it->get<bool>();
}

bool readWaystones(const ConfigStore::json& object) {
    if (!object.is_object()) {
        return true;
    }
    const auto it = object.find("waystones");
    if (it == object.end()) {
        return true;
    }
    if (it->is_boolean()) {
        return it->get<bool>();
    }
    if (it->is_object()) {
        const auto enabled = it->find("enabled");
        if (enabled != it->end() && enabled->is_boolean()) {
            return enabled->get<bool>();
        }
    }
    return true;
}

void setCheck(HWND check, bool value) {
    SendMessageW(check, BM_SETCHECK, value ? BST_CHECKED : BST_UNCHECKED, 0);
}

bool isChecked(HWND check) {
    return SendMessageW(check, BM_GETCHECK, 0, 0) == BST_CHECKED;
}

} // namespace

TravelWindow::TravelWindow(HWND parent, ConfigStore::json& travel)
        : parent_(parent),
          result_(travel),
          original_(travel.is_object() ? travel : ConfigStore::json::object()) {
}

bool TravelWindow::edit(HWND parent, ConfigStore::json& travel) {
    TravelWindow window(parent, travel);
    return window.run();
}

bool TravelWindow::run() {
    HINSTANCE instance = GetModuleHandleW(nullptr);
    WNDCLASSEXW windowClass{};
    windowClass.cbSize = sizeof(windowClass);
    windowClass.style = CS_HREDRAW | CS_VREDRAW;
    windowClass.lpfnWndProc = &TravelWindow::windowProc;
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
    const int width = 620;
    const int height = 350;
    const int x = parentRect.left + (parentRect.right - parentRect.left - width) / 2;
    const int y = parentRect.top + (parentRect.bottom - parentRect.top - height) / 2;

    running_ = true;
    hwnd_ = CreateWindowExW(
            WS_EX_DLGMODALFRAME | WS_EX_TOOLWINDOW,
            kWindowClass,
            L"传送开关",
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

LRESULT CALLBACK TravelWindow::windowProc(HWND hwnd, UINT message, WPARAM wparam, LPARAM lparam) {
    TravelWindow* self = reinterpret_cast<TravelWindow*>(GetWindowLongPtrW(hwnd, GWLP_USERDATA));
    if (message == WM_NCCREATE) {
        auto* create = reinterpret_cast<CREATESTRUCTW*>(lparam);
        self = static_cast<TravelWindow*>(create->lpCreateParams);
        SetWindowLongPtrW(hwnd, GWLP_USERDATA, reinterpret_cast<LONG_PTR>(self));
        self->hwnd_ = hwnd;
    }
    if (self != nullptr) {
        return self->handleMessage(message, wparam, lparam);
    }
    return DefWindowProcW(hwnd, message, wparam, lparam);
}

LRESULT TravelWindow::handleMessage(UINT message, WPARAM wparam, LPARAM lparam) {
    switch (message) {
        case WM_CREATE:
            createControls();
            return 0;
        case WM_COMMAND: {
            const int id = LOWORD(wparam);
            const int code = HIWORD(wparam);
            if (id == ID_OK && code == BN_CLICKED) {
                applyValues();
                complete(true);
                return 0;
            }
            if (id == ID_CANCEL && code == BN_CLICKED) {
                complete(false);
                return 0;
            }
            return 0;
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
            return DefWindowProcW(hwnd_, message, wparam, lparam);
    }
}

void TravelWindow::createControls() {
    font_ = CreateFontW(
            -18, 0, 0, 0, FW_NORMAL, FALSE, FALSE, FALSE,
            DEFAULT_CHARSET, OUT_DEFAULT_PRECIS, CLIP_DEFAULT_PRECIS,
            CLEARTYPE_QUALITY, DEFAULT_PITCH | FF_DONTCARE, L"Microsoft YaHei UI"
    );
    if (font_ == nullptr) {
        font_ = static_cast<HFONT>(GetStockObject(DEFAULT_GUI_FONT));
    }

    const auto label = [this](HWND& target, const wchar_t* text) {
        target = CreateWindowExW(
                0, L"STATIC", text,
                WS_CHILD | WS_VISIBLE | SS_LEFT,
                0, 0, 0, 0, hwnd_, nullptr, GetModuleHandleW(nullptr), nullptr
        );
        SendMessageW(target, WM_SETFONT, reinterpret_cast<WPARAM>(font_), TRUE);
    };

    const auto check = [this](HWND& target, const wchar_t* text) {
        target = CreateWindowExW(
                0, L"BUTTON", text,
                WS_CHILD | WS_VISIBLE | WS_TABSTOP | BS_AUTOCHECKBOX,
                0, 0, 0, 0, hwnd_, nullptr, GetModuleHandleW(nullptr), nullptr
        );
        SendMessageW(target, WM_SETFONT, reinterpret_cast<WPARAM>(font_), TRUE);
    };

    label(titleLabel_, L"跨维度传送开关");
    label(hintText_,
          L"两个维度之间传送需要离开方允许离开且进入方允许进入。\r\n"
          L"其他模组与 Waystones 是附加开关，关闭后对应方式无法进出。\r\n"
          L"字段未写时默认允许；OP 4 管理员不受这些开关限制。");
    check(allowOutgoingCheck_, L"允许离开该维度（allow_outgoing）");
    check(allowIncomingCheck_, L"允许进入该维度（allow_incoming）");
    check(otherModsCheck_, L"允许其他模组传送（other_mods）");
    check(waystonesCheck_, L"允许 Waystones 传送（waystones）");

    const auto button = [this](HWND& target, const wchar_t* text, int id) {
        target = CreateWindowExW(
                0, L"BUTTON", text,
                WS_CHILD | WS_VISIBLE | WS_TABSTOP | BS_PUSHBUTTON,
                0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(id),
                GetModuleHandleW(nullptr), nullptr
        );
        SendMessageW(target, WM_SETFONT, reinterpret_cast<WPARAM>(font_), TRUE);
    };
    button(okButton_, L"确定", ID_OK);
    button(cancelButton_, L"取消", ID_CANCEL);

    loadValues();
    layoutControls();
}

void TravelWindow::layoutControls() {
    RECT client{};
    GetClientRect(hwnd_, &client);
    const int width = client.right - client.left;
    const int height = client.bottom - client.top;

    MoveWindow(titleLabel_, 16, 16, width - 32, 28, TRUE);
    MoveWindow(hintText_, 16, 50, width - 32, 72, TRUE);
    MoveWindow(allowOutgoingCheck_, 16, 134, width - 32, 24, TRUE);
    MoveWindow(allowIncomingCheck_, 16, 164, width - 32, 24, TRUE);
    MoveWindow(otherModsCheck_, 16, 194, width - 32, 24, TRUE);
    MoveWindow(waystonesCheck_, 16, 224, width - 32, 24, TRUE);

    const int buttonWidth = 96;
    const int buttonY = height - 44;
    MoveWindow(okButton_, width - 32 - buttonWidth * 2 - 8, buttonY, buttonWidth, 28, TRUE);
    MoveWindow(cancelButton_, width - 16 - buttonWidth, buttonY, buttonWidth, 28, TRUE);
}

void TravelWindow::loadValues() {
    setCheck(allowOutgoingCheck_, readFlag(original_, "allow_outgoing"));
    setCheck(allowIncomingCheck_, readFlag(original_, "allow_incoming"));
    setCheck(otherModsCheck_, readFlag(original_, "other_mods"));
    setCheck(waystonesCheck_, readWaystones(original_));
}

void TravelWindow::applyValues() {
    ConfigStore::json result = original_;
    if (!result.is_object()) {
        result = ConfigStore::json::object();
    }
    result["allow_outgoing"] = isChecked(allowOutgoingCheck_);
    result["allow_incoming"] = isChecked(allowIncomingCheck_);
    result["other_mods"] = isChecked(otherModsCheck_);
    result["waystones"] = isChecked(waystonesCheck_);
    result_ = std::move(result);
}

void TravelWindow::complete(bool accepted) {
    accepted_ = accepted;
    if (hwnd_ != nullptr) {
        DestroyWindow(hwnd_);
    }
}

} // namespace dmui
