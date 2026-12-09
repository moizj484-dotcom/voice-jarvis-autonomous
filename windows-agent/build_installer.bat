@echo off
setlocal
cd /d "%~dp0"
python -m pip install -r requirements.txt || exit /b 1
pyinstaller --noconfirm jarvis.spec || exit /b 1
set ISCC="%ProgramFiles(x86)%\Inno Setup 6\ISCC.exe"
if not exist %ISCC% set ISCC="%LOCALAPPDATA%\Programs\Inno Setup 6\ISCC.exe"
%ISCC% installer.iss || (echo Install Inno Setup 6 first: https://jrsoftware.org/isdl.php & exit /b 1)
echo Done: installer_output\VoiceAssistantSetup.exe
