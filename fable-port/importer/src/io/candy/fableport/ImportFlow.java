package io.candy.fableport;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** One picker result, one worker and a cancellable transfer up to the final directory commit. */
final class ImportFlow implements IsoImport.Progress {
    private static final int RUNNING=0, CANCELLED=1, FINISHING=2;
    private final AtomicInteger state=new AtomicInteger(RUNNING);
    private final Consumer<Update> observer;

    static final class Update {
        final String label;
        final int permille; // -1 for operations with no byte denominator
        final boolean finishing;
        Update(IsoImport.Phase phase,long done,long total,int files,int count){
            finishing=phase==IsoImport.Phase.PUBLISH;
            if(phase==IsoImport.Phase.INDEX||finishing){
                label=finishing?"Finishing installation…":"Checking the disc layout…";
                permille=-1;
                return;
            }
            String title;
            switch(phase){
                case READ_IMAGE: title="Checking the ISO (1/3)"; break;
                case COPY_ASSETS: title="Preparing game files (2/3)"; break;
                case VERIFY_ASSETS: title="Verifying game files (3/3)"; break;
                default: throw new IllegalArgumentException("Unknown import phase");
            }
            if(done<0||done>total||total<=0||total>Long.MAX_VALUE/1000L
                    ||files<0||files>count)throw new IllegalArgumentException("Invalid import counters");
            permille=(int)(1000L*done/total);
            label=title+"   "+permille/10+"."+permille%10+"%\n"
                +done/1000000+" / "+total/1000000+" MB   ·   "+files+" / "+count+" files";
        }
    }

    /** Offer setup after a missing-game check only. An unknown live tree is never a resume target. */
    static boolean canStart(Path game){
        try {
            if(Files.notExists(game,NOFOLLOW_LINKS))return true;
            if(!Files.isDirectory(game,NOFOLLOW_LINKS))return false;
            try(DirectoryStream<Path> files=Files.newDirectoryStream(game)){
                return !files.iterator().hasNext();
            }
        } catch(IOException|RuntimeException ignored){return false;}
    }

    ImportFlow(Consumer<Update> observer){this.observer=observer;}
    boolean cancel(){return state.compareAndSet(RUNNING,CANCELLED);}
    boolean cancelled(){return state.get()==CANCELLED;}
    @Override public boolean proceed(IsoImport.Phase phase,long done,long total,int files,int count){
        if(phase==IsoImport.Phase.PUBLISH){
            // Resolve the cancel versus commit race before any UI callback is enqueued.
            if(!state.compareAndSet(RUNNING,FINISHING))return false;
        } else if(state.get()!=RUNNING)return false;
        observer.accept(new Update(phase,done,total,files,count));
        return !cancelled();
    }
}
