package io.candy.fableport;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import java.nio.file.Path;
import java.nio.file.Files;
import java.io.IOException;
import java.util.Arrays;
import java.util.Map;

/** One validated set of release defaults, shared by the launcher and the game process. */
final class PlayerOptions {
    enum Option {
        RES("lowerResolution","Scene resolution",0,"1280 × 720","960 × 540"),
        RATE("rate","Frame rate",2,"Native 60","Native 30","30 + LSFG 2×","60 + LSFG 2×"),
        GRAIN("grain","Film grain",0),
        DEPTH("depthOfField","Depth of field",0),
        AA("fxaa","Anti-aliasing",0,"Standard","FXAA"),
        DETAIL("highCharacterDetail","Character detail",0,"Standard","High"),
        PANEL("radar","Lower display",1),
        FPS("stats","FPS counter",1),
        PACE("pacing","Pacing",0,"Synced","Low latency"),
        LEAD("presentLead","Present lead",2,"8.3 ms","16.7 ms","25 ms"),
        FLOW("flowScale","Flow scale",2,"50%","75%","100%"),
        QUALITY("motionQuality","Motion",1,"Performance","Quality"),
        HISTORY("history","History",0,"Normal","Strict"),
        GUARD("trailGuard","Trail guard",1);
        final String key,label;
        final int initial;
        final String[] choices;
        Option(String key,String label,int initial,String... choices){
            this.key=key;this.label=label;this.initial=initial;
            this.choices=choices.length==0?new String[]{"Off","On"}:choices;
        }
        boolean valid(int i){return i>=0&&i<choices.length;}
        boolean binary(){return choices.length==2;}
    }
    static final Option[] GRAPHICS={Option.RES,Option.RATE,Option.GRAIN,Option.DEPTH,Option.AA,
            Option.DETAIL,Option.PANEL,Option.FPS};
    static final Option[] FRAMES={Option.RATE,Option.PACE,Option.LEAD,Option.FLOW,
            Option.QUALITY,Option.HISTORY,Option.GUARD};
    private static final Option[] ALL=Option.values();
    private final int[] values=new int[ALL.length];
    PlayerOptions(){for(Option o:ALL)set(o,o.initial);}
    PlayerOptions copy(){
        PlayerOptions other=new PlayerOptions();
        System.arraycopy(values,0,other.values,0,values.length);
        return other;
    }
    int get(Option o){return values[o.ordinal()];}
    boolean on(Option o){return get(o)!=0;}
    void set(Option o,int i){if(o.valid(i))values[o.ordinal()]=i;}
    void step(Option o,int direction){
        if(o==Option.AA&&wantsFrames())return;
        set(o,Math.floorMod(get(o)+direction,o.choices.length));
    }
    String value(Option o){return o.choices[o==Option.AA&&wantsFrames()?0:get(o)];}
    boolean wantsFrames(){return get(Option.RATE)>=2;}
    int rate(){int m=get(Option.RATE);return m==1||m==2?30:60;}
    int lead(){return 1+get(Option.LEAD);}
    int flow(){return 50+25*get(Option.FLOW);}
    int output(boolean available){return rate()*(wantsFrames()&&available?2:1);}
    String summary(boolean available){
        return wantsFrames()&&available?rate()+" → "+output(true)+" FPS":rate()+" FPS native";
    }
    static boolean local(SharedPreferences s){
        try{return s.getBoolean("localSave",true);}catch(ClassCastException invalid){return true;}
    }
    static PlayerOptions read(SharedPreferences prefs){
        PlayerOptions out=new PlayerOptions();
        Map<String,?> saved=prefs.getAll();
        for(Option o:ALL){
            Object value=saved.get(o.key);
            if(o.binary()&&value instanceof Boolean)out.set(o,(Boolean)value?1:0);
            else if(!o.binary()&&value instanceof Integer)out.set(o,(Integer)value);
            else if((o==Option.GRAIN||o==Option.DEPTH)&&Boolean.FALSE.equals(saved.get("reduced")))
                out.set(o,1);
        }
        return out;
    }
    private void put(SharedPreferences.Editor edit,Option o){
        if(o.binary())edit.putBoolean(o.key,on(o));else edit.putInt(o.key,get(o));
    }
    void save(SharedPreferences prefs){
        SharedPreferences.Editor edit=prefs.edit().remove("reduced");
        for(Option o:ALL)put(edit,o);
        edit.apply();
    }
    Intent attach(Intent launch){
        return launch.putExtra("presentation",values.clone());
    }
    static PlayerOptions from(Intent launch){
        PlayerOptions out=new PlayerOptions();
        int[] raw=launch.getIntArrayExtra("presentation");
        if(raw!=null&&raw.length==ALL.length)for(Option o:ALL)out.set(o,raw[o.ordinal()]);
        return out;
    }

    // SharedPreferences caches are process-local. Only the launcher writes them.
    // The child publishes changed fields in a small atomic record for the next resume.
    private int changes;
    private static Path exchange(Context c){
        return c.getNoBackupFilesDir().toPath().resolve("quick-settings-v1");
    }
    private void update(Option o,int value){
        if(o.valid(value)&&get(o)!=value){set(o,value);changes|=1<<o.ordinal();}
    }
    void panel(Context c,int enabled,int rate,int pacing,int history,int lead,int flow,int quality){
        update(Option.RATE,enabled!=0?(rate==30?2:3):(rate==30?1:0));
        update(Option.PACE,pacing);update(Option.HISTORY,history);
        update(Option.LEAD,lead-1);update(Option.FLOW,(flow-50)/25);update(Option.QUALITY,quality);
        publish(c);
    }
    void toggle(Context c,Option o,boolean value){update(o,value?1:0);publish(c);}
    private void publish(Context c){
        if(changes==0)return;
        Path file=exchange(c);
        try{
            byte[] record=new byte[ALL.length];
            Arrays.fill(record,(byte)-1);
            for(Option o:ALL)if((changes&(1<<o.ordinal()))!=0)record[o.ordinal()]=(byte)get(o);
            AtomicRecord.write(file,record);
        }catch(IOException e){android.util.Log.w("Lollipop","Could not persist quick settings");}
    }
    static void collect(Context c,SharedPreferences prefs){
        Path file=exchange(c);
        if(!Files.isRegularFile(file))return;
        try{
            byte[] raw=Files.readAllBytes(file);
            if(raw.length!=ALL.length){Files.deleteIfExists(file);return;}
            PlayerOptions options=read(prefs);
            SharedPreferences.Editor editor=prefs.edit();
            for(Option o:ALL){
                int i=raw[o.ordinal()];
                if(o.valid(i)){options.set(o,i);options.put(editor,o);}
            }
            if(editor.commit())Files.deleteIfExists(file);
        }catch(IOException ignored){ /* Keep the saved launch preferences. */ }
    }
}
