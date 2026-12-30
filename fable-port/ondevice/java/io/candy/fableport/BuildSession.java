package io.candy.fableport;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import static io.candy.fableport.SessionFiles.*;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.*;

/** Start work on the pinned executable in parallel with the full read-only ISO check.
 * Only a completed import and a successfully linked private module can publish a receipt. */
final class BuildSession implements IsoImport.Progress,MobileBuilder.Report {
    static final class Update {
        final String label;
        final int permille;
        final boolean finishing;
        Update(String label,int permille,boolean finishing){
            this.label=label;this.permille=permille;this.finishing=finishing;
        }
    }
    interface Importer { void install(IsoImport.Progress progress)throws Exception; }
    private static final int ACTIVE=0, PAUSED=1, COMMIT=2;
    private final AtomicInteger state=new AtomicInteger(ACTIVE);
    private final Consumer<Update> observer;
    private final IntSupplier parallelism;
    private final Path base,card,binaries;
    private final Identity legacy;
    private final String recipe,volume;
    private final BuildKit.Assets assets;
    private final MobileBuilder.Command runner;
    private final MobileBuilder.Generator generator;
    private final long start=System.nanoTime();
    private volatile boolean aborted;
    private volatile Exception buildError;
    private volatile File result;
    private volatile String step="Checking the ISO";
    private volatile int disk,code,completed;
    private volatile boolean onCard,linked;
    private Path work;
    private Thread compiler;
    private MobileBuilder builder;
    private long importMs,lastPost,compilerStartMs;
    private int high;
    BuildSession(Path base,Path card,String volume,Identity legacy,Path binaries,String recipe,BuildKit.Assets assets,
                 IntSupplier workers,MobileBuilder.Command runner,MobileBuilder.Generator generator,Consumer<Update> observer){
        this.base=base;this.card=card;this.volume=volume;this.binaries=binaries;this.recipe=recipe;this.legacy=legacy;
        this.assets=assets;this.parallelism=workers;this.runner=runner;this.generator=generator;this.observer=observer;
    }
    boolean cancel(){return state.compareAndSet(ACTIVE,PAUSED);}
    boolean paused(){return state.get()==PAUSED;}
    public boolean cancelled(){return paused()||aborted;}
    public int workers(){return parallelism.getAsInt();}
    private long elapsed(){return TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start);}
    private synchronized void post(boolean force){
        if(cancelled())return;
        long now=elapsed();
        if(!force&&now-lastPost<300)return;
        lastPost=now;
        boolean end=state.get()==COMMIT;
        int value=end?995:((onCard?0:disk*32/100)+(onCard?code*98/100:code*66/100));
        high=Math.max(high,Math.min(995,value));
        String clock=String.format(Locale.ROOT,"%d:%02d",now/60000,(now/1000)%60);
        String first=end?"Saving your build":linked?"Game code ready":step;
        if(first.equals("Compiling"))first+="  "+completed+" / "+MobileBuilder.COUNT;
        String second=onCard?"Game files ready":disk>=1000?"Disc verified":"Disc "+disk/10+"%";
        observer.accept(new Update(first+"\n"+second+"   ·   "+clock+" elapsed",high,end));
    }
    public void step(String text,int n,int total){
        step=text;completed=n;
        if(total>0){
            code=Math.max(code,155+790*n/total);
            if(text.startsWith("Linking"))code=955;
        }else code=Math.max(code,text.startsWith("Preparing")?8:25);
        post(false);
    }
    public boolean proceed(IsoImport.Phase phase,long done,long total,int files,int count)throws IOException{
        if(buildError!=null&&!paused())throw cause(buildError);
        if(cancelled())return false;
        switch(phase){
            case READ_IMAGE:disk=(int)(330L*done/total);break;
            case COPY_ASSETS:disk=330+(int)(450L*done/total);break;
            case VERIFY_ASSETS:disk=780+(int)(210L*done/total);break;
            case PUBLISH:disk=995;break;
            default:break;
        }
        post(false);
        return !cancelled();
    }
    @Override public void executable(FileChannel source,long offset,long bytes)throws IOException{
        check(compiler==null&&bytes==legacy.exeBytes&&offset>=0&&offset<=source.size()-bytes,
              "Choose the supported Xbox 360 disc image.");
        Path path=work.resolve("input.xex");
        Files.deleteIfExists(path);
        MessageDigest hash=BuildReceipt.digest();
        try(FileChannel out=FileChannel.open(path,CREATE_NEW,WRITE,NOFOLLOW_LINKS)){
            ByteBuffer block=ByteBuffer.allocate(512*1024);
            for(long done=0;done<bytes;){
                BuildKit.active(this);block.clear();block.limit((int)Math.min(block.capacity(),bytes-done));
                int n=source.read(block,offset+done);
                check(n>0,"Could not read the game executable.");
                hash.update(block.array(),0,n);
                block.flip();while(block.hasRemaining())check(out.write(block)>0,"Could not prepare the game code.");
                done+=n;
            }
        }
        check(legacy.exe.equals(BuildReceipt.hex(hash.digest())),"This disc revision is unsupported. Choose the USA / Europe Xbox 360 ISO.");
        builder=new MobileBuilder(work,binaries,recipe,assets,this,runner,generator);
        compilerStartMs=elapsed();
        compiler=new Thread(()->{
            try{
                result=builder.build();
                linked=true;code=1000;post(true);
            }catch(Exception error){buildError=error;}
            catch(OutOfMemoryError oom){buildError=new IOException("Close other apps, then resume setup.",oom);}
        },"Game compiler");
        compiler.start();
    }
    private static IOException cause(Throwable e){
        if(e instanceof IOException)return (IOException)e;
        return new IOException("The game build stopped. Resume setup to try again.",e);
    }
    private void waitForCompiler()throws IOException{
        check(compiler!=null,"No supported game executable was found.");
        try{
            while(compiler.isAlive()){compiler.join(500);post(false);}
        }catch(InterruptedException interrupted){
            Thread.currentThread().interrupt();throw new InterruptedIOException("Setup paused.");
        }
        BuildKit.active(this);
        if(buildError!=null)throw cause(buildError);
        check(result!=null&&linked,"The build is incomplete. Resume setup to try again.");
    }
    private void stop(){
        aborted=true;
        if(compiler==null)return;
        boolean interrupted=Thread.interrupted();
        while(compiler.isAlive()){
            try{compiler.join(500);}catch(InterruptedException e){interrupted=true;}
        }
        if(interrupted)Thread.currentThread().interrupt();
    }
    // Only under the installer lease, before starting workers or after joining them.
    // Every retry re-extracts the tools and input, prepares its own PCH and relinks.
    private void reclaimScratch()throws IOException{
        for(String name:new String[]{"input.xex","common.pch",MODULE}){
            Path file=work.resolve(name);
            if(regular(file))Files.delete(file);
        }
        for(String name:new String[]{"tmp","kit",".translate",".adapt"})
            BuildKit.discard(work,name);
        // Leave the entire translated tree and committed object/receipt pairs in place.
        Path objects=work.resolve("objects");
        if(!directory(objects))return;
        Set<String> parts=new HashSet<>(Arrays.asList("lollipop_init.cpp.part","stream_budget.cpp.part"));
        for(int i=0;i<MobileBuilder.UNITS;i++)parts.add("lollipop_recomp."+i+".cpp.part");
        try(DirectoryStream<Path> files=Files.newDirectoryStream(objects,"*.cpp.part")){
            for(Path part:files)if(parts.contains(part.getFileName().toString())&&regular(part))Files.delete(part);
        }
    }
    private void saveTimings(long total,boolean installed){
        Map<String,Long> times=new LinkedHashMap<>(builder.timings());
        times.put("importMs",importMs);times.put("compilerStartMs",compilerStartMs);
        times.put("alreadyInstalled",installed?1L:0L);times.put("elapsedMs",total);
        StringBuilder body=new StringBuilder("recipe="+recipe+"\n");
        for(Map.Entry<String,Long> pair:times.entrySet())body.append(pair.getKey()).append('=').append(pair.getValue()).append('\n');
        try{AtomicRecord.write(base.resolve("last-build.txt"),body.toString().getBytes(StandardCharsets.US_ASCII));}
        catch(IOException ignored){ /* Reporting never invalidates a committed install. */ }
    }
    void run(Importer importer)throws Exception{
        check(recipe.matches("[a-f0-9]{64}"),"Unknown compiler version.");
        Path storage=folder(base,"installer");
        try(Lease ignored=new Lease(storage)){
            BuildKit.active(this);
            String tag="work-"+recipe;
            try(DirectoryStream<Path> old=Files.newDirectoryStream(storage)){
                for(Path prior:old){
                    String name=prior.getFileName().toString();
                    if(!name.equals(tag)&&name.matches("work-[0-9a-f]{64}")&&directory(prior))
                        BuildKit.discard(storage,name);
                }
            }
            work=folder(storage,tag);
            // A killed process may have left a second copy of the translation here.
            // Reclaim that space before evaluating the reserve, including on cold starts.
            reclaimScratch();
            BuildKit.active(this);
            onCard=importer==null;
            if(onCard)step="Checking installed files";
            boolean prepared=directory(work.resolve("android/generated/default"));
            check(work.toFile().getUsableSpace()>=(prepared?768L:1536L)*1024*1024,
                prepared?"Free 768 MiB of device storage to resume.":"Free 1.5 GiB of device storage for temporary build files.");
            check(directory(card)&&card.toFile().getUsableSpace()>=(96L<<20),"Free space on your game card and try again.");
            try{
                post(true);
                if(importer!=null)importer.install(this);
                else{
                    check(BuildReceipt.installed(card,legacy),"Reinsert the game card and check the installed files.");
                    try(FileChannel in=FileChannel.open(card.resolve("game").resolve(EXE),READ,NOFOLLOW_LINKS)){
                        executable(in,0,in.size());
                    }
                }
                importMs=elapsed();
                disk=1000;post(true);
                waitForCompiler();
                if(!state.compareAndSet(ACTIVE,COMMIT))throw new InterruptedIOException("Setup paused.");
                post(true);
                BuildReceipt.publish(base,card,volume,recipe,legacy,result.toPath());
                try{BuildKit.discard(storage,tag);}catch(IOException cleanup){ /* Retry on a later build. */ }
                saveTimings(elapsed(),onCard);
            }finally{
                stop();
                if(directory(work))try{reclaimScratch();}
                catch(IOException cleanup){ /* Retry under the next lease without masking the pause or error. */ }
            }
        }
    }
}
