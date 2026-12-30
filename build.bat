@echo off
chcp 65001 >nul
setlocal enabledelayedexpansion
cd /d "%~dp0"

set "SDK=C:\Android\sdk"
set "PLATFORM=%SDK%\platforms\android-33\android.jar"
set "BT=%SDK%\build-tools\34.0.0"
set "NDK=C:\Android\ndk\android-ndk-r16b"
set "OPUS_DIR=%CD%\opus\opus-1.5.2"

if not exist "%JAVA_HOME%\bin\javac.exe" (
    for /d %%D in ("C:\Program Files\Eclipse Adoptium\jdk-17*") do set "JAVA_HOME=%%~fD"
)
set "JB=%JAVA_HOME%\bin"

set "CP="
set "JARS="
for %%F in (libs\*.jar) do (
    set "CP=!CP!%%F;"
    set "JARS=!JARS! %%F"
)
if "%CP%"=="" ( echo Положи три jar Bouncy Castle в папку libs & goto :fail )

rem ================= СБОРКА libopus.so =================
if not exist libs\armeabi\libopus.so (
    if exist "%OPUS_DIR%\libs\armeabi\libopus.so" (
        if not exist libs\armeabi mkdir libs\armeabi
        copy /Y "%OPUS_DIR%\libs\armeabi\libopus.so" libs\armeabi\ >nul
        echo libopus.so взята из папки Opus
    ) else (
        echo Сборка libopus через ndk-build...
        if not exist "%NDK%\ndk-build.cmd" (
            echo ОШИБКА: не найден %NDK%\ndk-build.cmd
            goto :fail
        )
        if not exist "%OPUS_DIR%\Android.mk" (
            echo ОШИБКА: нет %OPUS_DIR%\Android.mk
            goto :fail
        )
        if not exist "%OPUS_DIR%\Application.mk" (
            echo ОШИБКА: нет %OPUS_DIR%\Application.mk
            goto :fail
        )
        call "%NDK%\ndk-build.cmd" -j4 ^
            NDK_PROJECT_PATH="%OPUS_DIR%" ^
            APP_BUILD_SCRIPT="%OPUS_DIR%\Android.mk" ^
            NDK_APPLICATION_MK="%OPUS_DIR%\Application.mk"
        if errorlevel 1 (
            echo ОШИБКА сборки libopus
            goto :fail
        )
        if not exist "%OPUS_DIR%\libs\armeabi\libopus.so" (
            echo ОШИБКА: libopus.so не появилась
            goto :fail
        )
        if not exist libs\armeabi mkdir libs\armeabi
        copy /Y "%OPUS_DIR%\libs\armeabi\libopus.so" libs\armeabi\ >nul
        echo libopus.so готова
    )
)

for %%D in (gen classes dex) do if exist build\%%D rmdir /s /q build\%%D
mkdir build\gen build\classes build\dex

if exist assets\emoji.zip goto :emoji_ok
if exist assets\emoji if not exist emoji_src move assets\emoji emoji_src
if exist emoji_src\1f600.png goto :emoji_zip
echo Downloading emoji...
powershell -NoProfile -ExecutionPolicy Bypass -Command "$ErrorActionPreference='Stop'; [Net.ServicePointManager]::SecurityProtocol='Tls12'; $ProgressPreference='SilentlyContinue'; Invoke-WebRequest 'https://github.com/jdecked/twemoji/archive/refs/heads/main.zip' -OutFile tw.zip -UseBasicParsing; Expand-Archive tw.zip tw -Force; New-Item -ItemType Directory -Force emoji_src | Out-Null; Copy-Item tw\*\assets\72x72\*.png emoji_src; Remove-Item tw,tw.zip -Recurse -Force"
if not exist emoji_src\1f600.png echo EMOJI DOWNLOAD FAILED
if not exist emoji_src\1f600.png goto :fail
:emoji_zip
powershell -NoProfile -ExecutionPolicy Bypass -Command "Compress-Archive -Path emoji_src\*.png -DestinationPath assets\emoji.zip -Force"
if not exist assets\emoji.zip echo EMOJI PACK FAILED
if not exist assets\emoji.zip goto :fail
if exist assets\emoji rmdir /s /q assets\emoji
:emoji_ok
echo Emoji OK
if not exist build\assets\licenses mkdir build\assets\licenses
copy /Y LICENSE build\assets\licenses\GPL-3.0.txt >nul || goto :fail
copy /Y NOTICE build\assets\licenses\NOTICE.txt >nul || goto :fail
copy /Y LICENSES\*.txt build\assets\licenses\ >nul || goto :fail
"%BT%\aapt2.exe" compile --dir res -o build\res.zip || goto :fail
"%BT%\aapt2.exe" link -o build\base.apk -I "%PLATFORM%" --manifest AndroidManifest.xml -R build\res.zip --java build\gen -A assets --auto-add-overlay || goto :fail
pushd build
for %%F in (assets\licenses\*.txt) do (
    "%BT%\aapt.exe" add base.apk assets/licenses/%%~nxF >nul
    if errorlevel 1 (
        popd
        goto :fail
    )
)
popd

dir /s /b src\*.java build\gen\*.java > build\sources.txt
"%JB%\javac.exe" -encoding UTF-8 --release 8 -classpath "%PLATFORM%;%CP%" -d build\classes @build\sources.txt || goto :fail
"%JB%\jar.exe" cf build\classes.jar -C build\classes . || goto :fail

"%JB%\java.exe" -cp "%BT%\lib\d8.jar" com.android.tools.r8.R8 --release --min-api 9 --lib "%PLATFORM%" --pg-conf rules.pro --output build\dex build\classes.jar %JARS% || goto :fail

pushd build\dex
"%BT%\aapt.exe" add ..\base.apk classes.dex >nul
popd

rem ================= УПАКОВКА libopus.so В APK =================
if not exist libs\armeabi\libopus.so (
    echo ОШИБКА: libs\armeabi\libopus.so отсутствует
    goto :fail
)
if not exist build\lib\armeabi mkdir build\lib\armeabi
copy /Y libs\armeabi\libopus.so build\lib\armeabi\ >nul
if not exist libs\armeabi\liboldwebp.so (
    call "%NDK%\ndk-build.cmd" NDK_PROJECT_PATH=. APP_BUILD_SCRIPT=native/webp/Android.mk APP_ABI=armeabi APP_PLATFORM=android-9 NDK_OUT=build/webp NDK_LIBS_OUT=build/webplibs -j4 || goto :fail
    copy /Y build\webplibs\armeabi\liboldwebp.so libs\armeabi\ >nul || goto :fail
)
copy /Y libs\armeabi\liboldwebp.so build\lib\armeabi\ >nul || goto :fail
copy /Y libs\armeabi\liboldcircle.so build\lib\armeabi\ >nul || goto :fail
if not exist build\lib\armeabi-v7a mkdir build\lib\armeabi-v7a
copy /Y build\lib\armeabi\*.so build\lib\armeabi-v7a\ >nul || goto :fail
if exist libs\armeabi-v7a\libopus.so copy /Y libs\armeabi-v7a\libopus.so build\lib\armeabi-v7a\ >nul
if exist libs\armeabi-v7a\liboldwebp.so copy /Y libs\armeabi-v7a\liboldwebp.so build\lib\armeabi-v7a\ >nul
set "EXTRA=lib/armeabi/libopus.so lib/armeabi/liboldwebp.so"
if exist libs\armeabi\libjingle_peerconnection_so.so (
    copy /Y libs\armeabi\libjingle_peerconnection_so.so build\lib\armeabi-v7a\ >nul || goto :fail
    set "EXTRA=lib/armeabi-v7a/libjingle_peerconnection_so.so"
)
pushd build
"%BT%\aapt.exe" add base.apk %EXTRA% lib/armeabi-v7a/libopus.so lib/armeabi-v7a/liboldwebp.so lib/armeabi-v7a/liboldcircle.so
if errorlevel 1 (
    popd
    echo ОШИБКА: не удалось добавить libopus.so в APK
    goto :fail
)
popd
echo Проверка содержимого APK:
"%BT%\aapt.exe" list build\base.apk | findstr /I "libopus"

if not exist debug.keystore "%JB%\keytool.exe" -genkeypair -keystore debug.keystore -storepass android -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
"%BT%\zipalign.exe" -f -p 4 build\base.apk build\aligned.apk || goto :fail
call "%BT%\apksigner.bat" sign --min-sdk-version 9 --ks debug.keystore --ks-pass pass:android --key-pass pass:android --out build\max.apk build\aligned.apk || goto :fail
echo ГОТОВО: build\max.apk
pause
exit /b 0

:fail
echo ОШИБКА СБОРКИ
pause
exit /b 1
