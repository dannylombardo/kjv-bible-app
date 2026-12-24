; Installer for the KJV Bible app. Build: iscc /DSource=<published folder> /DVersion=2.0.0 kjv-bible.iss
; Installs for the current user, so it never asks for an administrator.

#define AppName "KJV Bible"
#define AppExe "KJV Bible.exe"
#ifndef Version
  #define Version "2.0.0"
#endif

[Setup]
AppId={{0E6C7B52-6E0B-4C7E-9B07-7D1F3B6B2A11}
AppName={#AppName}
AppVersion={#Version}
AppPublisher=dannylombardo
DefaultDirName={autopf}\{#AppName}
PrivilegesRequired=lowest
DisableProgramGroupPage=yes
DisableDirPage=auto
DisableWelcomePage=yes
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
MinVersion=10.0.19041
SetupIconFile=..\KjvBible\Assets\icon.ico
UninstallDisplayIcon={app}\{#AppExe}
WizardStyle=modern dynamic
Compression=lzma2/max
SolidCompression=yes
CloseApplications=yes
RestartApplications=no
OutputBaseFilename=kjv-bible-windows-setup

[Tasks]
Name: desktopicon; Description: "{cm:CreateDesktopIcon}"; Flags: unchecked

[InstallDelete]
; Files of an earlier version that this one no longer has.
Type: filesandordirs; Name: "{app}\Assets"
Type: filesandordirs; Name: "{app}\audio"
Type: filesandordirs; Name: "{app}\runtimes"

[Files]
Source: "{#Source}\*"; DestDir: "{app}"; Excludes: "\audio"; Flags: recursesubdirs ignoreversion
; The recordings are compressed already.
Source: "{#Source}\audio\*"; DestDir: "{app}\audio"; Flags: recursesubdirs ignoreversion nocompression skipifsourcedoesntexist

[Icons]
Name: "{autoprograms}\{#AppName}"; Filename: "{app}\{#AppExe}"; AppUserModelID: "dannylombardo.KJVBible"
Name: "{autodesktop}\{#AppName}"; Filename: "{app}\{#AppExe}"; AppUserModelID: "dannylombardo.KJVBible"; Tasks: desktopicon

[Registry]
; kjvbible: links, such as kjvbible:John 3:16
Root: HKA; Subkey: "Software\Classes\kjvbible"; ValueType: string; ValueData: "URL:KJV Bible"; Flags: uninsdeletekey
Root: HKA; Subkey: "Software\Classes\kjvbible"; ValueType: string; ValueName: "URL Protocol"; ValueData: ""
Root: HKA; Subkey: "Software\Classes\kjvbible\DefaultIcon"; ValueType: string; ValueData: "{app}\{#AppExe},0"
Root: HKA; Subkey: "Software\Classes\kjvbible\shell\open\command"; ValueType: string; ValueData: """{app}\{#AppExe}"" ""%1"""

[Run]
Filename: "{app}\{#AppExe}"; Description: "{cm:LaunchProgram,{#AppName}}"; Flags: nowait postinstall skipifsilent

[UninstallDelete]
; Things the app can download again. Bookmarks, notes and settings are kept.
Type: filesandordirs; Name: "{localappdata}\{#AppName}\map"
Type: filesandordirs; Name: "{localappdata}\{#AppName}\models"

[Code]
function MsiEnumRelatedProducts(Upgrade: String; Reserved, Index: DWORD; Product: String): UINT;
  external 'MsiEnumRelatedProductsW@msi.dll stdcall';

{ The first Windows version was a separate MSI. Both would be called "KJV Bible" in the Start menu, so offer to remove it. }
procedure CurStepChanged(Step: TSetupStep);
var
  Product: String;
  Code: Integer;
begin
  if Step <> ssInstall then Exit;
  Product := StringOfChar(#0, 39);
  if MsiEnumRelatedProducts('{6F1C2F3E-5B0E-4F3A-9A77-1B2D3C4E5F60}', 0, 0, Product) <> 0 then Exit;
  SetLength(Product, 38);
  if SuppressibleMsgBox('The earlier version of KJV Bible is still installed. Remove it?' + #13#10#13#10 +
      'Your bookmarks, highlights, notes and plans are kept and will be in the new version.', mbConfirmation, MB_YESNO, IDYES) = IDYES then
    Exec('msiexec.exe', '/x ' + Product + ' /passive /norestart', '', SW_SHOW, ewWaitUntilTerminated, Code);
end;
