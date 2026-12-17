; Studio for Windows — the installer (built by GitHub Actions with Inno Setup).
; Installs for the current user only (no admin needed), adds Start menu and desktop shortcuts,
; and a newer Studio-Setup.exe installs over the old one, keeping your settings and videos.

#ifndef AppVersion
  #define AppVersion "1.0.0"
#endif

[Setup]
AppId={{6D3C1F4E-8B2A-4C55-9E1D-5A7B0C2E9F31}
AppName=Studio
AppVersion={#AppVersion}
AppPublisher=MiDoTheEng
DefaultDirName={localappdata}\Programs\Studio
DefaultGroupName=Studio
DisableProgramGroupPage=yes
PrivilegesRequired=lowest
OutputDir=build\installer
OutputBaseFilename=Studio-Setup
SetupIconFile=studio.ico
UninstallDisplayIcon={app}\Studio.exe
Compression=lzma2/max
SolidCompression=yes
WizardStyle=modern
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
CloseApplications=yes

[Tasks]
Name: "desktopicon"; Description: "Desktop shortcut"; GroupDescription: "Shortcuts:"

[Files]
Source: "build\dist\Studio\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{group}\Studio"; Filename: "{app}\Studio.exe"
Name: "{autodesktop}\Studio"; Filename: "{app}\Studio.exe"; Tasks: desktopicon

[Run]
Filename: "{app}\Studio.exe"; Description: "Open Studio"; Flags: nowait postinstall skipifsilent
