@echo off
setlocal
cd /d "%~dp0"
if exist "%USERPROFILE%\.jdks\java-21\bin\java.exe" set "JAVA_HOME=%USERPROFILE%\.jdks\java-21"
if not defined ANDROID_HOME set "ANDROID_HOME=%LOCALAPPDATA%\Android\Sdk"
if not exist "%ANDROID_HOME%" (
  echo Android SDK not found. Install Android Studio and open it once, then try again.
  exit /b 1
)
call gradlew.bat bundleRelease || exit /b 1
echo.
echo Your bundle: %~dp0app\build\outputs\bundle\release\app-release.aab
