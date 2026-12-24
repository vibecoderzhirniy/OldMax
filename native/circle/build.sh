#!/bin/bash
# Git Bash, NDK r16b and MSYS make on PATH. Run in native/circle.
set -e
ndk=/c/Android/ndk/android-ndk-r16b
export PATH="$PWD/tools/usr/bin:$ndk/toolchains/arm-linux-androideabi-4.9/prebuilt/windows-x86_64/bin:$PATH"
sys=$(cygpath -m "$ndk/platforms/android-14/arch-arm")
inc=$(cygpath -m "$ndk/sysroot/usr/include")
flags="-isystem $inc/arm-linux-androideabi -isystem $inc -D__ANDROID_API__=14 -march=armv5te -fPIC"
prefix=$(cygpath -m "$PWD/out")
cross=arm-linux-androideabi-

echo '1108b94cd4c6943bc569afff1f8ec8c6034594a80d2baebc2b043bb438847485  x264.tar.gz
27d87965c5b0ab857a0092aeb9f55d975becb7126d83aefe39ae24102492180b  ff.tar.xz' | sha256sum -c -
tar xf x264.tar.gz
tar xf ff.tar.xz
cd x264-stable
./configure --host=arm-linux-androideabi --cross-prefix=$cross --sysroot="$sys" --extra-cflags="$flags" --disable-asm --disable-cli --enable-static --enable-pic --disable-opencl --bit-depth=8 --disable-thread --prefix="$prefix"
make -j8 install-lib-static
cd ..
cd ffmpeg-5.1.7
sed -i 's/require_pkg_config libx264 x264 "stdint.h x264.h" x264_encoder_encode/require libx264 "stdint.h x264.h" x264_encoder_encode -lx264 -lm/' configure
./configure --enable-cross-compile --cc=arm-linux-androideabi-gcc --target-os=android --arch=arm --cpu=armv5te --sysroot="$sys" --cross-prefix=$cross --extra-cflags="$flags -I$prefix/include" --extra-ldflags="-L$prefix/lib" --disable-everything --disable-autodetect --disable-network --disable-doc --disable-debug --disable-asm --disable-pthreads --disable-avdevice --disable-postproc --disable-ffprobe --disable-ffplay --enable-gpl --enable-libx264 --enable-encoder=libx264,aac --enable-decoder=h264,mpeg4,h263,aac,amrnb --enable-parser=h264,mpeg4video,aac --enable-protocol=file --enable-demuxer=mov --enable-muxer=mp4 --enable-filter=crop,scale,setsar,aresample,format,transpose,hflip,vflip,fps --enable-small --enable-pic > ../ff.log 2>&1
sed -i 's/^#if HAVE_MMAP/#if 0/' libavutil/file.c
make -j12 ffmpeg >> ../ff.log 2>&1
cp ffmpeg ../../../libs/armeabi/liboldcircle.so
