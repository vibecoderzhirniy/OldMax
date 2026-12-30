package ru.maxold.app;

final class CallSupport {
    static boolean available(){
        return supported(android.os.Build.VERSION.SDK_INT,android.os.Build.CPU_ABI);
    }
    static boolean legacy(MainActivity ui){
        if(available()||!android.os.Build.CPU_ABI.startsWith("armeabi"))return false;
        try{
            Class.forName("ru.maxold.app.LegacyCall",false,CallSupport.class.getClassLoader());
            return new java.io.File(ui.getApplicationInfo().nativeLibraryDir,"liboldvoice.so").exists();
        }catch(Throwable missing){return false;}
    }
    static String engine(){return available()?"ru.maxold.app.RtcCall":"ru.maxold.app.LegacyCall";}
    static boolean supported(int api,String abi){
        return api>=16 && ("armeabi-v7a".equals(abi)||"arm64-v8a".equals(abi));
    }
}
