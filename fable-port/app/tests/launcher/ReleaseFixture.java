package io.candy.fableport;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import java.io.IOException;
import java.nio.file.Path;
import java.util.function.Consumer;

/** Synthetic boundary objects. No native libraries, storage, provider or game content. */
final class Fixture {
    enum State { READY, NATIVE, EMPTY, INCOMPLETE, REMOVED }
    static volatile State state;
    static volatile boolean trial;
    static volatile int preparations;
    static volatile int installs;
    static volatile boolean progressPosted;
    static volatile SessionFiles.Driver lastDriver;
    static volatile int drivers;
    static void reset(State mode) {
        state=mode; trial=false; preparations=0; installs=0; progressPosted=false;
        lastDriver=SessionFiles.Driver.SYSTEM;
        drivers=15;
    }
}

final class BuildInfo {
    static final long DRIVER_BYTES=0;
    static final String DRIVER_SHA="unused";
}

final class GameActivity extends Activity {}

final class Card {
    static final SessionFiles.Identity BUILD=new SessionFiles.Identity();
    final Path root=Path.of("synthetic-card");
    final String volume="FAKE-0001";
    static Card select(Context context,String expected) throws IOException {
        if(Fixture.state==Fixture.State.REMOVED)throw new IOException("Insert the prepared microSD card.");
        return new Card();
    }
    Path privateRoot(Context context){return Path.of("synthetic-private");}
}

final class SessionFiles {
    static final String BUSY="A test session is already running.";
    static boolean regular(Path path){return java.nio.file.Files.isRegularFile(path,java.nio.file.LinkOption.NOFOLLOW_LINKS);}
    static boolean directory(Path path){return java.nio.file.Files.isDirectory(path,java.nio.file.LinkOption.NOFOLLOW_LINKS);}
    static Path folder(Path path,String name)throws IOException{return java.nio.file.Files.createDirectories(path.resolve(name));}
    static final class Lease implements java.io.Closeable {
        Lease(Path dir){}
        public void close(){}
    }
    static final String MISSING="No extracted game";
    static final class Identity {final long exeBytes=1, titleBytes=1;}
    enum Driver {
        SYSTEM("system",""),TURNIP_Z("turnipz050","TurnipZ-0.5.0.zip"),
        THOR_360("mubemu360-1","Turnip-360-Thor-r1.zip"),
        MESA_CONTROL("mesa2633","Mesa-Turnip-26.3.3-control.zip");
        final String id,name;
        Driver(String id,String name){this.id=id;this.name=name;}
        static Driver select(String key){
            if("thor360".equals(key))return THOR_360;
            for(Driver kind:values())if(kind.id.equals(key))return kind;
            return SYSTEM;
        }
    }
    static String prepare(Path base,Path root,String volume,Identity identity)throws IOException{
        ++Fixture.preparations;
        if(Fixture.state==Fixture.State.EMPTY||Fixture.state==Fixture.State.INCOMPLETE)
            throw new IOException(MISSING);
        return "synthetic-ticket";
    }
    static final String DRIVER_SO="unused";
    interface DriverSource{java.io.InputStream open()throws IOException;}
    static void driver(Path files,Path root,Driver kind,DriverSource ignored,long bytes,String sha)throws IOException{
        // Synthetic menu availability. Do not read, extract, load or run any driver.
        if((Fixture.drivers&(1<<kind.ordinal()))==0)throw new IOException();
        Fixture.lastDriver=kind;
    }
    static Path frameGen(Path noBackup,Path root)throws IOException{
        return Fixture.state==Fixture.State.READY?Path.of("synthetic-optional"):null;
    }
    static Path privateFrameGen(Path noBackup)throws IOException{return frameGen(noBackup,null);}
}

final class ImportFlow {
    static final class Update {
        final String label="Preparing game files (2/3)   47.0%\n2820 / 6000 MB   ·   47 / 100 files";
        final int permille=470;
        final boolean finishing=false;
    }
    private volatile boolean stopped;
    final Consumer<Update> observer;
    ImportFlow(Consumer<Update> observer){this.observer=observer;}
    static boolean canStart(Path game){return Fixture.state==Fixture.State.EMPTY;}
    boolean cancel(){stopped=true;return true;}
    boolean cancelled(){return stopped;}
}

final class IsoPicker {
    static Intent choose(){return new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
        .setType("*/*").putExtra(Intent.EXTRA_LOCAL_ONLY,true).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);}
    static void install(Context context,Uri selected,ImportFlow flow)throws IOException{
        ++Fixture.installs;
        flow.observer.accept(new ImportFlow.Update());
        Fixture.progressPosted=true;
        // Keep the mock progress view open until the test cancels it.
        long until=System.nanoTime()+5_000_000_000L;
        while(!flow.cancelled()&&System.nanoTime()<until){
            try {Thread.sleep(5);}catch(InterruptedException stop){Thread.currentThread().interrupt();break;}
        }
        throw new IOException("Import paused");
    }
}
