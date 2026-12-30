"""Cross-build the audio-only ICE/DTLS-SRTP backend with the project's Windows NDK."""
from pathlib import Path
import concurrent.futures, subprocess, os, shutil
os.chdir(Path(__file__).resolve().parents[2])
def run(*args):
    subprocess.run(args,check=True)
deps = [('juice','paullouisageneau/libjuice','9e07c2bfbcb09229240f784f9f84c47e2526f6ff'),
        ('srtp','cisco/libsrtp','ee1a77c9f9dc02c42bda9901038c500c5efe4cfa'),
        ('mbed','Mbed-TLS/mbedtls','82e69999f91126589a28b70dd75b69fbcabe2711')]
for name,repo,rev in deps:
    path=Path('build')/name
    if not path.exists():
        run('git','init',path)
        run('git','-C',path,'fetch','--depth=1','https://github.com/'+repo+'.git',rev)
        run('git','-C',path,'checkout','--detach',rev)
    if subprocess.check_output(['git','-C',path,'rev-parse','HEAD']).decode().strip()!=rev:
        raise ValueError('Unexpected version in '+str(path))
ndk=Path(os.environ.get('OLDMAX_NDK','C:/Android/ndk/android-ndk-r16b'))
tool=str(ndk/'toolchains/arm-linux-androideabi-4.9/prebuilt/windows-x86_64/bin/arm-linux-androideabi-')
work=Path('build/voice')
work.mkdir(parents=True,exist_ok=True)
sysroot=ndk/'platforms/android-14/arch-arm'
for lib in ['libc.so','libdl.so','libm.so','liblog.so']:
    run(tool+'objcopy.exe','--remove-section=.ARM.attributes',sysroot/'usr/lib'/lib,work/lib)
inc=ndk/'sysroot/usr/include'
flags=['--sysroot='+str(sysroot),'-I'+str(inc/'arm-linux-androideabi'),'-I'+str(inc),
       '-D__ANDROID_API__=9','-march=armv5te','-mfloat-abi=soft','-std=gnu99','-fPIC','-fvisibility=hidden','-ffunction-sections','-fdata-sections','-O2','-Werror=implicit-function-declaration','-Wno-attributes']
mbed=['-Ibuild/mbed/include','-DMBEDTLS_SSL_DTLS_SRTP','-DMBEDTLS_PLATFORM_DEV_RANDOM="/dev/urandom"']
juice=['-Ibuild/juice/include/juice','-DNO_SERVER','-DUSE_NETTLE=0','-DJUICE_STATIC']
srtp=['-Ibuild/srtp/include','-Ibuild/srtp/crypto/include','-Ibuild/voice','-DHAVE_CONFIG_H']
(work/'config.h').write_text('#define PACKAGE_VERSION "2.7.0"\n#define PACKAGE_STRING "libsrtp 2.7.0"\n#define CPU_RISC 1\n'+''.join('#define HAVE_'+k+' 1\n' for k in 'ARPA_INET_H INTTYPES_H NETINET_IN_H STDINT_H STDLIB_H SYS_SOCKET_H SYS_TYPES_H UNISTD_H INET_ATON INET_PTON UINT8_T UINT16_T UINT32_T UINT64_T INT32_T INLINE'.split()))
jobs=[]
for f in Path('build/mbed/library').glob('*.c'):jobs.append((f,mbed))
for f in Path('build/juice/src').glob('*.c'):
    if f.stem=='server':
        continue
    if f.stem=='timestamp':
        # CLOCK_BOOTTIME was introduced in Linux 2.6.39. Gingerbread kernels
        # can expose the constant in NDK headers but reject it at runtime.
        source=f.read_text()
        old="if (clock_gettime(clock_id, &ts))"
        if source.count(old)!=1:
            raise ValueError("Unexpected libjuice timestamp implementation")
        source=source.replace(old,"if (clock_gettime(clock_id, &ts) && clock_gettime(CLOCK_MONOTONIC, &ts))")
        patched=work/'timestamp.c'
        patched.write_text(source)
        jobs.append((patched,juice+['-Ibuild/juice/src']))
    else:
        jobs.append((f,juice))
for sub,names in [('srtp','srtp'),('crypto/cipher','cipher cipher_test_cases null_cipher aes aes_icm'),('crypto/hash','auth auth_test_cases null_auth hmac sha1'),('crypto/kernel','alloc crypto_kernel err key'),('crypto/math','datatypes'),('crypto/replay','rdb rdbx')]:
    for name in names.split():jobs.append((Path('build/srtp')/sub/(name+'.c'),srtp))
jobs.append((Path('native/voice/bridge.c'),mbed+juice+srtp+['-Ibuild/juice/src','-Iopus/opus-1.5.2/include']))
def compile_one(job):
    f,extra=job
    out=work/('_'.join(f.parts)+'.o')
    if not out.exists() or out.stat().st_mtime<max(f.stat().st_mtime,Path(__file__).stat().st_mtime):
        run(tool+'gcc.exe',*extra,*flags,'-c',f,'-o',out)
    return out.as_posix()
with concurrent.futures.ThreadPoolExecutor(6) as pool:
    objects=list(pool.map(compile_one,jobs))
(work/'objects.rsp').write_text('\n'.join(objects))
run(tool+'gcc.exe',*flags,'-shared','-Wl,--no-undefined,--gc-sections,-z,noexecstack,-z,relro,-soname,liboldvoice.so','-s','-Lbuild/voice','@build/voice/objects.rsp','-Llibs/armeabi','-lopus','-llog','-lm','-o',work/'liboldvoice.so')
shutil.copyfile(work/'liboldvoice.so','rtc/liboldvoice.so')
