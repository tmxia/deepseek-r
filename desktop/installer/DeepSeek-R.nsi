; DeepSeek-R Windows installer (NSIS)
; 包装 jpackage app-image 为单文件安装器。口径：per-user 免 UAC、分步向导带目录选择、
; 开始菜单/桌面快捷方式、HKCU 卸载项；用户数据目录 lib\data 卸载时保留。
; 对应官方 Electron 桌面端的 NSIS 交付形态（运行时仍为自带 JBR，不引入 Node/Python）。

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
VIAddVersionKey /LANG=1033 "FileDescription" "DeepSeek-R Setup"
VIAddVersionKey /LANG=1033 "LegalCopyright" "${APP_PUBLISHER}"
VIAddVersionKey /LANG=1033 "ProductVersion" "${APP_VERSION}"

Icon "..\icons\DeepSeek-R.ico"
UninstallIcon "..\icons\DeepSeek-R.ico"

!include MUI2.nsi
!include LogicLib.nsh

!define MUI_ABORTWARNING
!define MUI_FINISHPAGE_RUN "$INSTDIR\bin\${APP_EXE}"
!define MUI_FINISHPAGE_RUN_TEXT "Launch DeepSeek-R"

!insertmacro MUI_PAGE_WELCOME
!insertmacro MUI_PAGE_DIRECTORY
!insertmacro MUI_PAGE_INSTFILES
!insertmacro MUI_PAGE_FINISH

!insertmacro MUI_LANGUAGE "English"

Section "Main"
    SetOutPath $INSTDIR
    ; 整体拷贝 jpackage app-image（bin/ 启动器、lib/app jar、lib/runtime JBR、原生库）。
    File /r "..\build\compose\binaries\app-image\DeepSeek-R\*"

    ; 开始菜单快捷方式
    CreateDirectory "$SMPROGRAMS\DeepSeek-R"
    CreateShortCut "$SMPROGRAMS\DeepSeek-R\DeepSeek-R.lnk" "$INSTDIR\bin\${APP_EXE}" "" "" "$INSTDIR"

    ; 桌面快捷方式
    CreateShortCut "$DESKTOP\DeepSeek-R.lnk" "$INSTDIR\bin\${APP_EXE}" "" "" "$INSTDIR"

    ; 卸载器
    WriteUninstaller "$INSTDIR\Uninstall.exe"

    ; 注册表卸载项（HKCU，per-user）
    WriteRegStr HKCU "${REGKEY}" "DisplayName" "${APP_NAME}"
    WriteRegStr HKCU "${REGKEY}" "DisplayVersion" "${APP_VERSION}"
    WriteRegStr HKCU "${REGKEY}" "Publisher" "${APP_PUBLISHER}"
    WriteRegStr HKCU "${REGKEY}" "InstallLocation" "$INSTDIR"
    WriteRegStr HKCU "${REGKEY}" "UninstallString" '"$INSTDIR\Uninstall.exe"'
    WriteRegStr HKCU "${REGKEY}" "DisplayIcon" '"$INSTDIR\bin\${APP_EXE}"'
SectionEnd

Section "Uninstall"
    ; 快捷方式
    Delete "$DESKTOP\DeepSeek-R.lnk"
    Delete "$SMPROGRAMS\DeepSeek-R\DeepSeek-R.lnk"
    RMDir "$SMPROGRAMS\DeepSeek-R"

    ; 程序文件；保留 lib\data 用户数据目录（会话/附件/缓存/配置）。
    Delete "$INSTDIR\bin\${APP_EXE}"
    RMDir "$INSTDIR\bin"
    RMDir /r "$INSTDIR\lib\app"
    RMDir /r "$INSTDIR\lib\runtime"
    Delete "$INSTDIR\lib\libapplauncher.dll"
    Delete "$INSTDIR\lib\DeepSeek-R.ico"
    Delete "$INSTDIR\lib\DeepSeek-R.png"
    ; RMDir 非 /r 不删非空目录：lib\data 存在时 lib 保留。
    RMDir "$INSTDIR\lib"

    ; 卸载器与注册表项
    Delete "$INSTDIR\Uninstall.exe"
    RMDir "$INSTDIR"
    DeleteRegKey HKCU "${REGKEY}"
SectionEnd
