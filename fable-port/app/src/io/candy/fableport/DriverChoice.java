package io.candy.fableport;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.system.Os;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import static io.candy.fableport.SessionFiles.Driver;

/** The desired driver, the staged driver and the last confirmed device are independent. */
final class DriverChoice {
    static final String BRAND="MubEmu Turnip 360";
    static String label(Driver d){
        switch(d){
            case THOR_360:return BRAND;
            case TURNIP_Z:return "TurnipZ 0.5.0";
            case MESA_CONTROL:return "Mesa 26.3.3";
            default:return "System";
        }
    }
    static boolean supported(){
        if(!android.os.Process.is64Bit())return false;
        String soc=Build.SOC_MODEL.toUpperCase(Locale.ROOT);
        // Use known Snapdragon Adreno families only. Unknown devices keep Android's loader.
        return "kalama".equalsIgnoreCase(Build.BOARD)||"AYN Thor".equalsIgnoreCase(Build.MODEL)||
                soc.matches("SM(8250|8350|8450|8475|8550|8650|7475|7550|7675)([-_ ].*)?");
    }
    static Driver recommended(){return supported()?Driver.THOR_360:Driver.SYSTEM;}
    static Driver wanted(SharedPreferences settings){
        String key;
        try{key=settings.getString("driver",null);}catch(ClassCastException e){key=null;}
        return key==null?recommended():Driver.select(key);
    }
    static Driver prepare(Context context,Path root,Driver selected)throws IOException{
        if(selected==Driver.THOR_360&&!supported())throw new IOException("This device uses the system driver.");
        SessionFiles.driver(context.getFilesDir().toPath(),root,selected,
                ()->context.getAssets().open("drivers/"+SessionFiles.DRIVER_SO),
                BuildInfo.DRIVER_BYTES,BuildInfo.DRIVER_SHA);
        return selected;
    }
    private static File marker(Context c){return new File(c.getNoBackupFilesDir(),"custom-starting");}
    private static Path receipt(Context c){
        return c.getNoBackupFilesDir().toPath().resolve("presented-driver-v1");
    }
    static boolean recovery(Context c){return marker(c).exists();}
    static void reset(Context c)throws IOException{Files.deleteIfExists(marker(c).toPath());}
    static Driver begin(Context c,Driver request){
        // A stale marker survives an interrupted startup. A shortcut cannot bypass recovery.
        if(request==Driver.SYSTEM)return request;
        try{return marker(c).createNewFile()?request:Driver.SYSTEM;}
        catch(IOException|SecurityException unavailable){return Driver.SYSTEM;}
    }
    static String last(Context c){
        try{
            String key=new String(Files.readAllBytes(receipt(c)),StandardCharsets.US_ASCII);
            for(Driver d:Driver.values())if(d.id.equals(key))return label(d);
        }catch(IOException ignored){}
        return "No session yet";
    }
    // Called only after a successful original frame. Slot 0 includes native loader fallback.
    static void presented(Context c,Driver request){
        String slot=Os.getenv("LOLLIPOP_DRIVER_SLOT");
        Driver actual="6".equals(slot)?Driver.THOR_360:"1".equals(slot)?Driver.TURNIP_Z:
                "3".equals(slot)?Driver.MESA_CONTROL:"0".equals(slot)?Driver.SYSTEM:null;
        if(actual==null)return;
        try{
            AtomicRecord.write(receipt(c),actual.id.getBytes(StandardCharsets.US_ASCII));
            if(actual!=Driver.SYSTEM&&actual==request)reset(c);
        }catch(IOException e){/* Keep the system fallback until a reliable startup. */}
    }
    private DriverChoice(){}
}
