; DeepSeek-R Windows installer (NSIS)
; 包装 jpackage app-image 为单文件安装器。口径：per-user 免 UAC、分步向导带目录选择、
; 开始菜单/桌面快捷方式、HKCU 卸载项；用户数据目录 data\ 卸载时保留。
; 对应官方 Electron 桌面端的 NSIS 交付形态（运行时仍为自带 JBR，不引入 Node/Python）。
;
; Windows jpackage app-image 布局（与 Linux 的 bin/ + lib/ 不同）：
;   DeepSeek-R/
;     DeepSeek-R.exe   启动器（根目录）
;     app/             jar + cfg
;     runtime/         自带 JBR
;     data/            用户数据（运行时生成，安装包内不含）

Unicode true

!define APP_NAME "DeepSeek-R"
!define APP_VERSION "0.1.0"
!define APP_PUBLISHER "tmxia"
!define APP_EXE "DeepSeek-R.exe"

!define REGKEY "Software\Microsoft\Windows\CurrentVersion\Uninstall\DeepSeek-R"

Name "${APP_NAME}"
OutFile "DeepSeek-R-setup.exe"
InstallDir "$LOCALAPPDATA\Programs\DeepSeek-R"
InstallDirRegKey HKCU "${REGKEY}" "InstallLocation"
RequestExecutionLevel user
ShowInstDetails show
ShowUninstDetails show

VIProductVersion "0.1.0.0"
VIAddVersionKey /LANG=1033 "ProductName" "${APP_NAME}"
VIAddVersionKey /LANG=1033 "CompanyName" "${APP_PUBLISHER}"
VIAddVersionKey /LANG=1033 "FileVersion" "${APP_VERSION}"
VIAddVersionKey /LANG=1033 "FileDescription" "DeepSeek-R Setup"
VIAddVersionKey /LANG=1033 "LegalCopyright" "${APP_PUBLISHER}"
VIAddVersionKey /LANG=1033 "ProductVersion" "${APP_VERSION}"

!include MUI2.nsh
!include LogicLib.nsh
!include nsDialogs.nsh
!include WinMessages.nsh

; 安装器/卸载器图标：MUI2 下裸 Icon/UninstallIcon 指令不生效，会被 MUI 内置默认
; modern-install.ico 覆盖；必须用 MUI_ICON/MUI_UNICON define（在任何 MUI_PAGE 之前）。
!define MUI_ICON "../icons/DeepSeek-R.ico"
!define MUI_UNICON "../icons/DeepSeek-R.ico"

; 桌面快捷方式选项：默认勾选；安装段按勾选状态决定是否写桌面快捷方式。
Var DesktopCheckBox
Var DesktopShortcutFlag
Var DesktopDialog

; ---- 品牌化现代向导界面（对齐 electron-builder 现代 NSIS 观感）----
; 欢迎/完成页左侧品牌竖栏；目录/安装中页顶部页眉横图；卸载侧复用同一组位图。
!define MUI_WELCOMEFINISHPAGE_BITMAP "bmp\welcome.bmp"
!define MUI_UNWELCOMEFINISHPAGE_BITMAP "bmp\welcome.bmp"
!define MUI_HEADERIMAGE
!define MUI_HEADERIMAGE_BITMAP "bmp\header.bmp"
!define MUI_UNHEADERIMAGE_BITMAP "bmp\header.bmp"
; 页面背景与品牌蓝协调（浅灰白）。
!define MUI_BGCOLOR "FFFFFF"

!define MUI_ABORTWARNING
; 内置 RUN 直接拉起 exe，不保证工作目录；jpackage 启动器按相对路径定位 runtime/ 与 app/，
; 必须在回调里 SetOutPath $INSTDIR 后再启动，否则相对资源解析失败、进程起不来（勾选无效）。
; FUNCTION 模式下 MUI_FINISHPAGE_RUN 仅作复选框开关、不带 exe 参数，启动动作交给 LaunchApp。
!define MUI_FINISHPAGE_RUN
!define MUI_FINISHPAGE_RUN_TEXT "立即启动 DeepSeek-R"
!define MUI_FINISHPAGE_RUN_FUNCTION "LaunchApp"

!insertmacro MUI_PAGE_WELCOME
!insertmacro MUI_PAGE_DIRECTORY
; 快捷方式选项页：目录选择之后、复制文件之前，勾选是否创建桌面快捷方式。
Page custom DesktopShortcutPage DesktopShortcutLeave
!insertmacro MUI_PAGE_INSTFILES
!insertmacro MUI_PAGE_FINISH

!insertmacro MUI_UNPAGE_WELCOME
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES

; 默认简体中文（首项为兜底语言），English 作为系统无匹配时的回退。
!insertmacro MUI_LANGUAGE "SimpChinese"
!insertmacro MUI_LANGUAGE "English"

; 桌面快捷方式选项默认勾选；.onInit 显式落初值，避免 leave 回调未触发时 flag 为空导致条件判定落空。
Function .onInit
    StrCpy $DesktopShortcutFlag ${BST_CHECKED}
FunctionEnd

Function DesktopShortcutPage
    !insertmacro MUI_HEADER_TEXT "快捷方式" "选择是否在桌面创建快捷方式"
    nsDialogs::Create 1018
    Pop $DesktopDialog
    ${If} $DesktopDialog == error
        Abort
    ${EndIf}
    ${NSD_CreateLabel} 120u 70u 260u 20u "安装完成后可在开始菜单中找到 ${APP_NAME}。"
    ${NSD_CreateCheckBox} 120u 110u 260u 20u "在桌面创建快捷方式"
    Pop $DesktopCheckBox
    ; 回退再进入本页时，按已记录的勾选状态恢复，避免每次进页被重置为勾选。
    ${If} $DesktopShortcutFlag == ${BST_CHECKED}
        ${NSD_SetState} $DesktopCheckBox ${BST_CHECKED}
    ${Else}
        ${NSD_SetState} $DesktopCheckBox ${BST_UNCHECKED}
    ${EndIf}
    nsDialogs::Show
FunctionEnd

Function DesktopShortcutLeave
    ${NSD_GetState} $DesktopCheckBox $DesktopShortcutFlag
FunctionEnd

; 完成页“立即启动”回调：先把工作目录切到 $INSTDIR，再拉起启动器。
; ExecShell 无独立工作目录参数，工作目录由 SetOutPath 设定。
Function LaunchApp
    SetOutPath $INSTDIR
    ExecShell "" "$INSTDIR\${APP_EXE}" "" SW_SHOWNORMAL
FunctionEnd

Section "Main"
    SetOutPath $INSTDIR
    ; 整体拷贝 jpackage app-image（根目录启动器、app/ jar、runtime/ JBR）。
    File /r "..\build\compose\binaries\app-image\DeepSeek-R\*"

    ; 开始菜单快捷方式（无条件创建）
    CreateDirectory "$SMPROGRAMS\DeepSeek-R"
    CreateShortCut "$SMPROGRAMS\DeepSeek-R\DeepSeek-R.lnk" "$INSTDIR\${APP_EXE}" "" "$INSTDIR\${APP_EXE}" 0

    ; 桌面快捷方式：按选项页勾选状态创建。
    ${If} $DesktopShortcutFlag == ${BST_CHECKED}
        CreateShortCut "$DESKTOP\DeepSeek-R.lnk" "$INSTDIR\${APP_EXE}" "" "$INSTDIR\${APP_EXE}" 0
    ${EndIf}

    ; 卸载器
    WriteUninstaller "$INSTDIR\Uninstall.exe"

    ; 注册表卸载项（HKCU，per-user）
    WriteRegStr HKCU "${REGKEY}" "DisplayName" "${APP_NAME}"
    WriteRegStr HKCU "${REGKEY}" "DisplayVersion" "${APP_VERSION}"
    WriteRegStr HKCU "${REGKEY}" "Publisher" "${APP_PUBLISHER}"
    WriteRegStr HKCU "${REGKEY}" "InstallLocation" "$INSTDIR"
    WriteRegStr HKCU "${REGKEY}" "UninstallString" '"$INSTDIR\Uninstall.exe"'
    WriteRegStr HKCU "${REGKEY}" "DisplayIcon" '"$INSTDIR\${APP_EXE}"'
SectionEnd

Section "Uninstall"
    ; 快捷方式
    Delete "$DESKTOP\DeepSeek-R.lnk"
    Delete "$SMPROGRAMS\DeepSeek-R\DeepSeek-R.lnk"
    RMDir "$SMPROGRAMS\DeepSeek-R"

    ; 程序文件；保留 data\ 用户数据目录（会话/附件/缓存/配置/密钥）。
    RMDir /r "$INSTDIR\app"
    RMDir /r "$INSTDIR\runtime"
    Delete "$INSTDIR\${APP_EXE}"
    Delete "$INSTDIR\*.dll"
    Delete "$INSTDIR\*.ico"
    Delete "$INSTDIR\*.png"
    ; data\ 存在时根目录不会被 RMDir 清空；data\ 不存在才删空目录。
    RMDir "$INSTDIR"

    ; 卸载器与注册表项
    Delete "$INSTDIR\Uninstall.exe"
    DeleteRegKey HKCU "${REGKEY}"
SectionEnd
