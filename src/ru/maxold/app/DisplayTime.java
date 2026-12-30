package ru.maxold.app;
import java.text.SimpleDateFormat;
import java.util.*;

final class DisplayTime {
    static volatile int offset;
    static TimeZone zone(){
        TimeZone z=TimeZone.getDefault();
        if(offset==0)return z;
        return new SimpleTimeZone(z.getOffset(System.currentTimeMillis())+offset*3600000,"OldMax");
    }
    static SimpleDateFormat format(String pattern){return format(pattern,Locale.getDefault());}
    static SimpleDateFormat format(String pattern,Locale locale){
        SimpleDateFormat f=new SimpleDateFormat(pattern,locale);
        f.setTimeZone(zone());
        return f;
    }
}
