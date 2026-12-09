[Setup]
AppName=Voice Jarvis
AppVersion=1.0.0
AppPublisher=Voice Jarvis
DefaultDirName={autopf}\VoiceJarvis
DefaultGroupName=Voice Jarvis
OutputDir=installer_output
OutputBaseFilename=VoiceAssistantSetup
Compression=lzma2
SolidCompression=yes
ArchitecturesInstallIn64BitMode=x64compatible
PrivilegesRequired=lowest

[Files]
Source: "dist\VoiceJarvis\*"; DestDir: "{app}"; Flags: recursesubdirs createallsubdirs

[Icons]
Name: "{group}\Voice Jarvis"; Filename: "{app}\VoiceJarvis.exe"
Name: "{autodesktop}\Voice Jarvis"; Filename: "{app}\VoiceJarvis.exe"

[Run]
Filename: "{app}\VoiceJarvis.exe"; Description: "Launch Voice Jarvis"; Flags: nowait postinstall skipifsilent
