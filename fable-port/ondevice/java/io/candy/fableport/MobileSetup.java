package io.candy.fableport;

import android.app.ActivityManager;
import android.content.Context;
import android.net.Uri;
import android.os.PowerManager;
import java.io.File;
import java.io.IOException;
import java.util.function.Consumer;

/** Single setup action for a fresh ISO or a verified installation that needs a build. */
final class MobileSetup {
    static final class Update {
        final String label;
        final int permille;
        final boolean finishing;
        Update(BuildSession.Update u){label=u.label;permille=u.permille;finishing=u.finishing;}
    }
    private final Consumer<Update> observer;
    private volatile BuildSession current;
    private volatile boolean paused;
    MobileSetup(Consumer<Update> observer){this.observer=observer;}
    synchronized boolean cancel(){
        if(paused||current!=null&&!current.cancel())return false;
        paused=true;return true;
    }
    boolean cancelled(){return paused;}
    static boolean canBuild(Card card,String problem){
        return (SessionFiles.SIDECAR.equals(problem)||SessionFiles.WRONG.equals(problem))&&
            BuildReceipt.installed(card.root,Card.BUILD);
    }
    private static int workers(ActivityManager manager,PowerManager power){
        if(manager==null)return 2;
        ActivityManager.MemoryInfo info=new ActivityManager.MemoryInfo();
        manager.getMemoryInfo(info);
        long reserve=Math.max(768L<<20,info.threshold);
        long spare=info.availMem-reserve;
        int n=info.lowMemory||spare<(750L<<20)?1:spare<(1300L<<20)?2:spare<(1900L<<20)?3:
              spare<(2800L<<20)?4:5;
        if(power!=null){
            int status=power.getCurrentThermalStatus();
            if(status>=PowerManager.THERMAL_STATUS_SEVERE)return 1;
            if(status>=PowerManager.THERMAL_STATUS_MODERATE||power.isPowerSaveMode())n=Math.min(n,3);
        }
        return n;
    }
    void run(Context context,Uri selected)throws Exception{
        Context app=context.getApplicationContext();
        Card card=Card.select(app,selected==null?null:IsoPicker.volume(app,selected));
        File nativeDir=new File(app.getApplicationInfo().nativeLibraryDir);
        ActivityManager memory=app.getSystemService(ActivityManager.class);
        PowerManager power=app.getSystemService(PowerManager.class);
        BuildSession session=new BuildSession(card.privateRoot(app),card.root,card.volume,Card.BUILD,
            nativeDir.toPath(),BuildInfo.RECIPE,name->app.getAssets().open(name),
            ()->workers(memory,power),MobileBuilder.PROCESS,MobileGenerator::run,u->observer.accept(new Update(u)));
        synchronized(this){
            if(paused)throw new IOException("Setup paused.");
            current=session;
        }
        try{
            session.run(selected==null?null:progress->IsoPicker.install(app,selected,progress));
        }catch(MobileBuilder.CommandFailure problem){
            throw new IOException(problem.getMessage(),problem);
        }
    }
}
