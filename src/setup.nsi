Unicode true
!include "MUI2.nsh"
!include "LogicLib.nsh"
!include "x64.nsh"
!define PRODUCT "PaperMap 论文脑图阅读器"
!define ARP "Software\Microsoft\Windows\CurrentVersion\Uninstall\PaperMap"
Name "${PRODUCT}"
OutFile "../release/PaperMap-1.1.0-win64-Setup.exe"
InstallDir "D:\software\PaperMap"
RequestExecutionLevel user
SetCompressor /SOLID lzma
SetCompressorDictSize 32
ShowInstDetails show
ShowUninstDetails show
VIProductVersion "1.1.0.0"
VIAddVersionKey "ProductName" "PaperMap"
VIAddVersionKey "FileDescription" "PaperMap 论文脑图阅读器"
VIAddVersionKey "FileVersion" "1.1.0"
VIAddVersionKey "LegalCopyright" "PaperMap | Freeplane & Apache PDFBox notices included"
!define MUI_ICON "../src/papermap.ico"
!define MUI_UNICON "../src/papermap.ico"
!define MUI_ABORTWARNING
!define MUI_WELCOMEPAGE_TITLE "安装 PaperMap 论文脑图阅读器"
!define MUI_WELCOMEPAGE_TEXT "在同一窗口编辑脑图、阅读 PDF 和核对研究证据。$\r$\n$\r$\n本程序包含独立的 Freeplane 编辑器、Java 运行环境和 PDFBox 阅读组件。不会删除原版 Freeplane，亦不包含私人论文和用户数据。"
!insertmacro MUI_PAGE_WELCOME
!insertmacro MUI_PAGE_DIRECTORY
!insertmacro MUI_PAGE_INSTFILES
!define MUI_FINISHPAGE_RUN "$INSTDIR\PaperMap.exe"
!insertmacro MUI_PAGE_FINISH
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "SimpChinese"

Function .onInit
  ${IfNot} ${RunningX64}
    MessageBox MB_ICONSTOP "仅支持 64 位 Windows。"
    Abort
  ${EndIf}
  SetRegView 64
  SetShellVarContext current
  ReadRegStr $0 HKCU "${ARP}" "InstallLocation"
  ${If} $0 != ""
    StrCpy $INSTDIR "$0"
  ${Else}
    IfFileExists "D:\*.*" +2 0
    StrCpy $INSTDIR "$LOCALAPPDATA\Programs\PaperMap"
  ${EndIf}
FunctionEnd

Section "PaperMap"
  SetRegView 64
  SetShellVarContext current
  ReadRegStr $0 HKCU "${ARP}" "InstallLocation"
  ${If} $0 == $INSTDIR
  ${AndIf} ${FileExists} "$INSTDIR\PaperMap.exe"
  ${AndIf} ${FileExists} "$INSTDIR\plugins\org.freeplane.plugin.paperreader\lib\paper.jar"
    ClearErrors
    FileOpen $1 "$INSTDIR\plugins\org.freeplane.plugin.paperreader\lib\paper.jar" a
    ${If} ${Errors}
      MessageBox MB_OK|MB_ICONSTOP "请先保存并退出正在运行的 PaperMap。" /SD IDOK
      Abort
    ${EndIf}
    FileClose $1
  ${Else}
    IfFileExists "$INSTDIR\*.*" 0 +3
    MessageBox MB_OK|MB_ICONSTOP "请选择空目录或原有的 PaperMap 安装目录。" /SD IDOK
    Abort
  ${EndIf}
  SetOutPath "$INSTDIR"
  !include "payload.nsh"
  WriteUninstaller "$INSTDIR\Uninstall.exe"
  CreateDirectory "$SMPROGRAMS\PaperMap"
  CreateShortcut "$SMPROGRAMS\PaperMap\${PRODUCT}.lnk" "$INSTDIR\PaperMap.exe"
  CreateShortcut "$SMPROGRAMS\PaperMap\卸载 PaperMap.lnk" "$INSTDIR\Uninstall.exe"
  CreateShortcut "$DESKTOP\${PRODUCT}.lnk" "$INSTDIR\PaperMap.exe"
  WriteRegStr HKCU "${ARP}" "DisplayName" "${PRODUCT}"
  WriteRegStr HKCU "${ARP}" "DisplayVersion" "1.1.0"
  WriteRegStr HKCU "${ARP}" "InstallLocation" "$INSTDIR"
  WriteRegStr HKCU "${ARP}" "DisplayIcon" "$INSTDIR\PaperMap.exe"
  WriteRegStr HKCU "${ARP}" "UninstallString" '"$INSTDIR\Uninstall.exe"'
  WriteRegStr HKCU "${ARP}" "QuietUninstallString" '"$INSTDIR\Uninstall.exe" /S'
  WriteRegDWORD HKCU "${ARP}" "NoModify" 1
  WriteRegDWORD HKCU "${ARP}" "NoRepair" 1
  WriteRegStr HKCU "Software\Classes\PaperMap.mm" "" "PaperMap 思维导图"
  WriteRegStr HKCU "Software\Classes\PaperMap.mm\DefaultIcon" "" "$INSTDIR\PaperMap.exe,0"
  WriteRegStr HKCU "Software\Classes\PaperMap.mm\shell\open\command" "" '"$INSTDIR\PaperMap.exe" "%1"'
  WriteRegStr HKCU "Software\Classes\.mm\OpenWithProgids" "PaperMap.mm" ""
  ReadRegStr $0 HKCU "Software\Classes\.mm" ""
  ${If} $0 == ""
    WriteRegStr HKCU "Software\Classes\.mm" "" "PaperMap.mm"
  ${EndIf}
  System::Call 'shell32::SHChangeNotify(i 0x08000000,i 0,p 0,p 0)'
SectionEnd

Section "Uninstall"
  SetRegView 64
  SetShellVarContext current
  ReadRegStr $0 HKCU "${ARP}" "InstallLocation"
  ${If} $0 != $INSTDIR
    MessageBox MB_ICONSTOP "安装目录与登记不一致。"
    Abort
  ${EndIf}
  !include "remove.nsh"
  Delete "$DESKTOP\${PRODUCT}.lnk"
  Delete "$SMPROGRAMS\PaperMap\${PRODUCT}.lnk"
  Delete "$SMPROGRAMS\PaperMap\卸载 PaperMap.lnk"
  RMDir "$SMPROGRAMS\PaperMap"
  ReadRegStr $0 HKCU "Software\Classes\.mm" ""
  ${If} $0 == "PaperMap.mm"
    DeleteRegValue HKCU "Software\Classes\.mm" ""
  ${EndIf}
  DeleteRegValue HKCU "Software\Classes\.mm\OpenWithProgids" "PaperMap.mm"
  DeleteRegKey HKCU "Software\Classes\PaperMap.mm"
  DeleteRegKey HKCU "${ARP}"
  Delete "$INSTDIR\Uninstall.exe"
  RMDir "$INSTDIR"
  System::Call 'shell32::SHChangeNotify(i 0x08000000,i 0,p 0,p 0)'
SectionEnd
