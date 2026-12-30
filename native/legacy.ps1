param([switch]$ArmV7)
$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot
Set-Location $root
$ndk='C:/Android/ndk/android-ndk-r16b'
$cc="$ndk/toolchains/arm-linux-androideabi-4.9/prebuilt/windows-x86_64/bin/arm-linux-androideabi-gcc.exe"
$work=New-Item -ItemType Directory -Force $(if($ArmV7){"build/legacy-v7"}else{"build/legacy"})
$inc="$ndk/sysroot/usr/include"
# The API stubs carry Cortex-A8 attributes even for ARMv5. Only link their symbol tables.
$objcopy=$cc.Replace('gcc.exe','objcopy.exe')
foreach($lib in 'libdl','libc','libm','liblog','libjnigraphics'){
 & $objcopy --remove-section=.ARM.attributes "$ndk/platforms/android-14/arch-arm/usr/lib/$lib.so" "$work/$lib.so"
 if($LASTEXITCODE){throw "stub $lib"}
}
$archFlags=if($ArmV7){@('-march=armv7-a','-mfloat-abi=softfp','-mfpu=vfpv3-d16')}else{@('-march=armv5te','-mfloat-abi=soft')}
$flags=@("-L$work",'-Wno-attributes',"--sysroot=$ndk/platforms/android-14/arch-arm","-I$inc/arm-linux-androideabi","-I$inc",'-D__ANDROID_API__=14','-fPIC','-O2','-std=gnu99','-shared','-Wl,--no-undefined','-Wl,-z,noexecstack','-Wl,-z,relro','-s')+$archFlags
function Build-LegacyCodec($name,$sources,$extra){
 $list="$work/$name.rsp"
 $sources|ForEach-Object {$_.FullName.Replace('\','/')}|Set-Content $list -Encoding ascii
 & $cc @flags @extra "@$list" "-Wl,-soname,lib$name.so" -o "$work/lib$name.so" -ljnigraphics -llog -lm
 if($LASTEXITCODE){throw "$name failed"}
}
$opus='opus/opus-1.5.2'
$dirs=@('src','celt','silk','silk/fixed')
$files=@(Get-Item "$opus/opus_jni.c") + @($dirs|ForEach-Object {Get-ChildItem "$opus/$_/*.c"}|Where-Object Name -NotMatch 'demo|opus_compare')
Build-LegacyCodec opus $files (@('-DOPUS_BUILD','-DHAVE_LRINT','-DHAVE_LRINTF','-DFIXED_POINT','-DUSE_ALLOCA',"-I$opus/include")+@($dirs|ForEach-Object {"-I$opus/$_"}))
Build-LegacyCodec oldwebp (@(Get-Item native/webp/bridge.c)+@(Get-ChildItem native/webp/libwebp/src/*/*.c)) @('-Inative/webp/libwebp','-fvisibility=hidden')

