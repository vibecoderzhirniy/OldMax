param([switch]$Universal)
$ErrorActionPreference='Stop'
Set-Location (Split-Path $PSScriptRoot)
$stage=Join-Path $env:TEMP ('oldmax-rtc-'+[guid]::NewGuid())
New-Item -ItemType Directory $stage | Out-Null
New-Item -ItemType Directory -Force build | Out-Null
$stage | Set-Content build/rtc-dir.txt
try {
 Copy-Item src,assets,res,libs,LICENSES,LICENSE,NOTICE,debug.keystore,rules.pro -Destination $stage -Recurse
 Copy-Item rtc/src/* "$stage/src" -Recurse -Force
 Copy-Item rtc/lib/*.jar "$stage/libs"
 Copy-Item rtc/libjingle_peerconnection_so.so "$stage/libs/armeabi"
 $manifest=Get-Content AndroidManifest.xml -Raw
 if(!$Universal){$manifest=$manifest.Replace('minSdkVersion="9"','minSdkVersion="16"')}
 $manifest=$manifest.Replace('android:name=".MainActivity"', 'android:name=".MainActivity" android:launchMode="singleTop"')
 $manifest=$manifest.Replace('</activity>','<intent-filter><action android:name="android.intent.action.VIEW"/><category android:name="android.intent.category.DEFAULT"/><category android:name="android.intent.category.BROWSABLE"/><data android:scheme="https" android:host="max.ru" android:pathPrefix="/joincall/"/></intent-filter></activity>')
 $manifest.Replace('</application>','<receiver android:name=".DeclineCall" android:exported="false"/></application>').Replace('<application','<uses-permission android:name="android.permission.CAMERA"/><uses-permission android:name="android.permission.ACCESS_NETWORK_STATE"/><uses-feature android:name="android.hardware.camera" android:required="false"/><application') | Set-Content "$stage/AndroidManifest.xml" -Encoding utf8
 $bat=(Get-Content build.bat -Encoding UTF8 -Raw).Replace('pause','rem pause')
 if($Universal){
    $bat=$bat.Replace('set "EXTRA=lib/armeabi-v7a/libjingle_peerconnection_so.so"','set "EXTRA=!EXTRA! lib/armeabi-v7a/libjingle_peerconnection_so.so"')
    Copy-Item rtc/liboldvoice.so "$stage/libs/armeabi"
    $voice=@('copy /Y libs\armeabi\liboldvoice.so build\lib\armeabi\ >nul || goto :fail',
        'copy /Y libs\armeabi\liboldvoice.so build\lib\armeabi-v7a\ >nul || goto :fail',
        'set "EXTRA=lib/armeabi/libopus.so lib/armeabi/liboldwebp.so lib/armeabi/liboldvoice.so lib/armeabi-v7a/liboldvoice.so"')
    $bat=$bat.Replace('set "EXTRA=lib/armeabi/libopus.so lib/armeabi/liboldwebp.so"',($voice -join [Environment]::NewLine))
    $output='build/OldMax-Universal.apk'
 }else{
    $bat=$bat.Replace('min-api 9','min-api 16').Replace('min-sdk-version 9','min-sdk-version 16')
    $output='build/OldMax-RTC.apk'
 }
 [IO.File]::WriteAllText("$stage/build.bat",$bat)
 '-keep class !org.webrtc.ScreenCapturerAndroid*,org.webrtc.** { *; }','-keep class ru.maxold.app.DeclineCall { *; }','-keep class ru.maxold.app.RtcCall { *; }','-keep class ru.maxold.app.LegacyCall { *; }','-keep class ru.maxold.app.VoicePeer { *; }','-dontwarn android.support.annotation.Nullable','-dontwarn org.conscrypt.**','-dontwarn javax.annotation.**','-dontwarn org.codehaus.mojo.**'| Add-Content "$stage/rules.pro"
 & "$stage/build.bat" *> "$stage/result.log"
 if($LASTEXITCODE){Get-Content "$stage/result.log" -Tail 22;throw 'Build failed'}
 Copy-Item "$stage/build/max.apk" $output -Force
}finally{Remove-Item -LiteralPath "$stage/debug.keystore" -ErrorAction SilentlyContinue}


