package ru.maxold.app;

import java.io.*;

/** Convert locally. No network protocols in this build of FFmpeg. */
final class CircleEncoder {
    static boolean available(MainActivity ui){String abi=android.os.Build.CPU_ABI;return android.os.Build.VERSION.SDK_INT>=14 && ("armeabi-v7a".equals(abi)||"arm64-v8a".equals(abi)) && new File(ui.getApplicationInfo().nativeLibraryDir,"liboldcircle.so").canExecute();}
    static synchronized void convert(MainActivity ui,File source,File target) throws Exception {
        File tool=new File(ui.getApplicationInfo().nativeLibraryDir,"liboldcircle.so");
        if(!tool.canExecute())throw new IOException("Конвертер недоступен. Выберите «Как видео».");
        Process p=new ProcessBuilder(tool.toString(),"-nostdin","-loglevel","error","-y",
                "-threads","1","-i",source.toString(),"-t","60","-vf",
                "crop=min(iw\\,ih):min(iw\\,ih),scale=480:480:flags=fast_bilinear:out_color_matrix=bt709,setsar=1",
                "-r","15","-pix_fmt","yuv420p","-colorspace","bt709","-color_primaries","bt709",
                "-color_trc","bt709","-c:v","libx264","-profile:v","baseline","-preset","ultrafast",
                "-threads","1","-b:v","800k","-c:a","aac","-ac","1","-ar","48000","-b:a","96k",
                "-f","mp4",target.toString()).redirectErrorStream(true).start();
        try {
            BufferedReader reader=new BufferedReader(new InputStreamReader(p.getInputStream()));
            String line;
            while((line=reader.readLine())!=null)
                android.util.Log.w("OldMaxVideo",line.replace(source.toString(),"input").replace(target.toString(),"output"));
            reader.close();
            if(p.waitFor()!=0 || target.length()==0)throw new IOException("Камера записала неподдерживаемый формат");
        } finally {p.destroy();}
    }
}
