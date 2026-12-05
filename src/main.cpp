#include <windows.h>
#include <objbase.h>

#include "AppWindow.h"

int WINAPI WinMain(HINSTANCE instance, HINSTANCE, LPSTR, int showCommand) {
    const HRESULT comResult = CoInitializeEx(nullptr, COINIT_APARTMENTTHREADED);

    dmui::AppWindow app;
    if (!app.create(instance, showCommand)) {
        if (SUCCEEDED(comResult)) {
            CoUninitialize();
        }
        MessageBoxW(nullptr, L"窗口创建失败", L"Dimension Management UI", MB_OK | MB_ICONERROR);
        return 1;
    }

    const int result = app.run();
    if (SUCCEEDED(comResult)) {
        CoUninitialize();
    }
    return result;
}
