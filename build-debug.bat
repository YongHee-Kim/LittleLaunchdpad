@echo off
setlocal EnableExtensions
cd /d "%~dp0" || exit /b 1
set "bump=%~1"
if not defined bump set "bump=patch"
if not "%~2"=="" goto usage
if /i "%bump%"=="patch" goto build
if /i "%bump%"=="minor" goto build
if /i "%bump%"=="major" goto build
:usage
echo Usage: build-debug.bat [patch^|minor^|major]
exit /b 2

:build
if not exist ".gradle" mkdir ".gradle"
mkdir ".gradle\debug-apk.lock" 2>nul || (
    echo Cannot acquire build lock at .gradle\debug-apk.lock.
    exit /b 1
)
set "result=1"
if not exist apk-version.properties goto done
for /f "tokens=1,2 delims==" %%A in (apk-version.properties) do set "%%A=%%B"
for /f "tokens=1-3 delims=." %%A in ("%apkVersionName%") do (
    set "major=%%A"
    set "minor=%%B"
    set "patch=%%C"
)
if /i "%bump%"=="patch" set /a patch+=1
if /i "%bump%"=="minor" set /a minor+=1,patch=0
if /i "%bump%"=="major" set /a major+=1,minor=0,patch=0
set /a apkVersionCode+=1
set "apkVersionName=%major%.%minor%.%patch%"
if not defined JAVA_HOME if exist "%ProgramFiles%\Android\Android Studio\jbr\bin\java.exe" set "JAVA_HOME=%ProgramFiles%\Android\Android Studio\jbr"
call "%~dp0gradlew.bat" :app:assembleDebug "-PapkVersionName=%apkVersionName%" "-PapkVersionCode=%apkVersionCode%"
if errorlevel 1 goto done
> ".gradle\debug-apk.lock\version" echo apkVersionName=%apkVersionName%
>> ".gradle\debug-apk.lock\version" echo apkVersionCode=%apkVersionCode%
move /y ".gradle\debug-apk.lock\version" apk-version.properties >nul || goto done
echo Built %apkVersionName% for 64-bit ARM: app\build\outputs\apk\debug\app-debug.apk
echo The 32-bit ARM build is app\build\outputs\apk\debug\app-armeabi-v7a-debug.apk.
set "result=0"
:done
rmdir ".gradle\debug-apk.lock"
exit /b %result%
