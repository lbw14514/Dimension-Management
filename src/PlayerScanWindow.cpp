#include "PlayerScanWindow.h"

#include <windows.h>

namespace dmui {
namespace {

constexpr wchar_t kWindowClass[] = L"DimensionPlayerScanWindow";

enum ControlId : int {
    ID_LEVEL = 3001,
    ID_OK = 3002,
    ID_CANCEL = 3003,
};

const wchar_t* const kLevelLabels[] = {
        L"0 不豁免（默认）",
        L"1 权限 1 审核员",
        L"2 权限 2 管理员",
        L"3 权限 3 高级管理员",
        L"4 权限 4 拥有者",
};

} // namespace

PlayerScanWindow::PlayerScanWindow(HWND parent, ConfigStore& store)
        : parent_(parent), store_(store) {
}

bool PlayerScanWindow::edit(HWND parent, ConfigStore& store) {
    PlayerScanWindow window(parent, store);
    return window.run();
}

bool PlayerScanWindow::run() {
    HINSTANCE instance = GetModuleHandleW(nullptr);
    WNDCLASSEXW windowClass{};
    windowClass.cbSize = sizeof(windowClass);
    windowClass.style = CS_HREDRAW | CS_VREDRAW;
    windowClass.lpfnWndProc = &PlayerScanWindow::windowProc;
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
    const int width = 560;
    const int height = 300;
    const int x = parentRect.left + (parentRect.right - parentRect.left - width) / 2;
    const int y = parentRect.top + (parentRect.bottom - parentRect.top - height) / 2;

    running_ = true;
    hwnd_ = CreateWindowExW(
            WS_EX_DLGMODALFRAME | WS_EX_TOOLWINDOW,
            kWindowClass,
            L"玩家扫描",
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

LRESULT CALLBACK PlayerScanWindow::windowProc(HWND hwnd, UINT message, WPARAM wparam, LPARAM lparam) {
    PlayerScanWindow* self = reinterpret_cast<PlayerScanWindow*>(GetWindowLongPtrW(hwnd, GWLP_USERDATA));
    if (message == WM_NCCREATE) {
        auto* create = reinterpret_cast<CREATESTRUCTW*>(lparam);
        self = static_cast<PlayerScanWindow*>(create->lpCreateParams);
        SetWindowLongPtrW(hwnd, GWLP_USERDATA, reinterpret_cast<LONG_PTR>(self));
        self->hwnd_ = hwnd;
    }
    if (self != nullptr) {
        return self->handleMessage(message, wparam, lparam);
    }
    return DefWindowProcW(hwnd, message, wparam, lparam);
}

LRESULT PlayerScanWindow::handleMessage(UINT message, WPARAM wparam, LPARAM lparam) {
    switch (message) {
        case WM_CREATE:
            createControls();
            return 0;
        case WM_COMMAND: {
            const int id = LOWORD(wparam);
            const int code = HIWORD(wparam);
            if (id == ID_OK && code == BN_CLICKED) {
                applyValue();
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

void PlayerScanWindow::createControls() {
    font_ = CreateFontW(
            -18, 0, 0, 0, FW_NORMAL, FALSE, FALSE, FALSE,
            DEFAULT_CHARSET, OUT_DEFAULT_PRECIS, CLIP_DEFAULT_PRECIS,
            CLEARTYPE_QUALITY, DEFAULT_PITCH | FF_DONTCARE, L"Microsoft YaHei UI"
    );
    if (font_ == nullptr) {
        font_ = static_cast<HFONT>(GetStockObject(DEFAULT_GUI_FONT));
    }

    const auto label = [this](HWND& target, const wchar_t* text, DWORD style) {
        target = CreateWindowExW(
                0, L"STATIC", text,
                WS_CHILD | WS_VISIBLE | style,
                0, 0, 0, 0, hwnd_, nullptr, GetModuleHandleW(nullptr), nullptr
        );
        SendMessageW(target, WM_SETFONT, reinterpret_cast<WPARAM>(font_), TRUE);
    };

    label(titleLabel_, L"管理员扫描豁免", SS_LEFT);
    label(levelLabel_, L"豁免权限等级", SS_LEFT | SS_CENTERIMAGE);
    label(hintText_,
          L"达到所选权限等级的玩家不再扫描背包、饰品、末影箱、宠物和坐骑、装备。\r\n"
          L"世界里的容器照常审计；安全模式不豁免。",
          SS_LEFT);

    levelCombo_ = CreateWindowExW(
            WS_EX_CLIENTEDGE, L"COMBOBOX", L"",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | CBS_DROPDOWNLIST | WS_VSCROLL,
            0, 0, 0, 0, hwnd_, reinterpret_cast<HMENU>(ID_LEVEL),
            GetModuleHandleW(nullptr), nullptr
    );
    SendMessageW(levelCombo_, WM_SETFONT, reinterpret_cast<WPARAM>(font_), TRUE);
    for (const wchar_t* text : kLevelLabels) {
        SendMessageW(levelCombo_, CB_ADDSTRING, 0, reinterpret_cast<LPARAM>(text));
    }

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

    loadValue();
    layoutControls();
}

void PlayerScanWindow::layoutControls() {
    RECT client{};
    GetClientRect(hwnd_, &client);
    const int width = client.right - client.left;
    const int height = client.bottom - client.top;

    MoveWindow(titleLabel_, 16, 16, width - 32, 28, TRUE);
    MoveWindow(levelLabel_, 16, 58, 110, 24, TRUE);
    MoveWindow(levelCombo_, 132, 56, width - 148, 200, TRUE);
    MoveWindow(hintText_, 16, 92, width - 32, 110, TRUE);

    const int buttonWidth = 96;
    const int buttonY = height - 44;
    MoveWindow(okButton_, width - 32 - buttonWidth * 2 - 8, buttonY, buttonWidth, 28, TRUE);
    MoveWindow(cancelButton_, width - 16 - buttonWidth, buttonY, buttonWidth, 28, TRUE);
}

void PlayerScanWindow::loadValue() {
    int level = store_.exemptPermissionLevel();
    if (level < 0 || level > 4) {
        level = 0;
    }
    SendMessageW(levelCombo_, CB_SETCURSEL, static_cast<WPARAM>(level), 0);
}

void PlayerScanWindow::applyValue() {
    const int index = static_cast<int>(SendMessageW(levelCombo_, CB_GETCURSEL, 0, 0));
    if (index >= 0) {
        store_.setExemptPermissionLevel(index);
    }
}

void PlayerScanWindow::complete(bool accepted) {
    accepted_ = accepted;
    if (hwnd_ != nullptr) {
        DestroyWindow(hwnd_);
    }
}

} // namespace dmui
