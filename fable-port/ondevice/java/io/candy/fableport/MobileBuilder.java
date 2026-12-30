package io.candy.fableport;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static io.candy.fableport.SessionFiles.*;
import static io.candy.fableport.BuildKit.active;
import static java.nio.file.StandardCopyOption.*;

/** One private build at a time. The same job list is used by the Android and host tests. */
final class MobileBuilder {
    static final int UNITS=215, COUNT=UNITS+2;
    interface Report extends BuildKit.Stop {
        void step(String stage,int count,int total);
        int workers();
    }
    interface Generator {
        File run(File binaries,File kit,File workspace,File input,MobileGenerator.Progress progress)throws IOException;
    }
    interface Command {
        void run(List<String> command,File work,String name,long timeoutSeconds,BuildKit.Stop stop)throws IOException;
    }
    static final class CommandFailure extends IOException {
        final int status;
        CommandFailure(String job,int status){
            super("Build stopped at "+job+" (code "+status+"). Close other apps and resume.");
            this.status=status;
        }
    }
    static final Command PROCESS=(command,work,name,seconds,stop)->{
        active(stop);
        File log=new File(work,"logs/"+name+".log");
        ProcessBuilder builder=new ProcessBuilder(command).directory(work).redirectErrorStream(true).redirectOutput(log);
        Map<String,String> env=builder.environment();
        env.put("TMPDIR",new File(work,"tmp").getAbsolutePath());
        env.put("LC_ALL","C");env.put("LANG","C");env.put("TZ","UTC");
        Process child;
        try{child=builder.start();}
        catch(IOException|SecurityException e){
            throw new IOException("Android couldn't start the compiler. Check internal storage and reinstall the full APK if needed.",e);
        }
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(seconds);
        try{
            child.getOutputStream().close();
            while(!child.waitFor(250,TimeUnit.MILLISECONDS)){
                active(stop);
                if(System.nanoTime()>=end)throw new IOException("Build step "+name+" timed out. Resume to retry.");
            }
            active(stop);
            if(child.exitValue()!=0)throw new CommandFailure(name,child.exitValue());
        }catch(InterruptedException ex){
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("Setup paused.");
        }finally{
            if(child.isAlive()){
                child.destroyForcibly();
                boolean interrupted=Thread.interrupted();
                try{child.waitFor(5,TimeUnit.SECONDS);}
                catch(InterruptedException e){interrupted=true;}
                if(interrupted)Thread.currentThread().interrupt();
            }
        }
    };

    private final Path work,bin;
    private final Report progress;
    private final Command command;
    private final Generator generator;
    private final BuildKit.Assets assets;
    private final String recipe;
    private final AtomicBoolean abort=new AtomicBoolean();
    private final Map<String,Long> times=new LinkedHashMap<>();
    private int running,ceiling=5;
    MobileBuilder(Path work,Path bin,String recipe,BuildKit.Assets assets,Report report,Command run,Generator generator){
        this.work=work;this.bin=bin;this.assets=assets;this.progress=report;
        this.recipe=recipe;this.command=run;this.generator=generator;
    }
    private boolean stopped(){return abort.get()||progress.cancelled();}
    private void tick(String stage,int count,int total)throws IOException{
        active(this::stopped);
        progress.step(stage,count,total);
    }
    private static long millis(long start){return TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start);}
    private void mark(String stage,long start){times.put(stage,millis(start));}
    Map<String,Long> timings(){return new LinkedHashMap<>(times);}
    private List<String> clang(Path kit){
        List<String> args=new ArrayList<>();
        Collections.addAll(args,bin.resolve("libllvm.so").toString(),"clang");
        for(String s:MobileProfile.FLAGS)
            args.add(s.replace("${KIT}",kit.toString()).replace("${WORK}",work.toString()));
        return args;
    }
    private static boolean object(Path p)throws IOException{
        if(!regular(p)||Files.size(p)<64||Files.size(p)>(128L<<20))return false;
        byte[] h=new byte[20];
        try(DataInputStream in=new DataInputStream(Files.newInputStream(p))){in.readFully(h);}
        return h[0]==127&&h[1]==69&&h[2]==76&&h[3]==70&&h[4]==2&&h[5]==1
            &&h[16]==1&&h[17]==0&&(h[18]&255)==183&&h[19]==0;
    }
    private static Path objectPath(Path dir,File f){return dir.resolve(f.getName()+".o");}
    private static Path markPath(Path dir,File f){return dir.resolve(f.getName()+".ok");}
    private String stamp(File f,Path target)throws IOException{
        return recipe+"\n"+f.getName()+"\n"+BuildReceipt.hash(f.toPath())+"\n"+BuildReceipt.hash(target)+"\n";
    }
    private boolean reuse(Path dir,File f)throws IOException{
        Path receipt=markPath(dir,f),target=objectPath(dir,f);
        if(!regular(receipt)||Files.size(receipt)>512||!object(target))return false;
        return stamp(f,target).equals(new String(Files.readAllBytes(receipt),StandardCharsets.US_ASCII));
    }
    private synchronized void enter()throws IOException{
        for(;;){
            active(this::stopped);
            if(running<Math.max(1,Math.min(ceiling,progress.workers()))){running++;return;}
            try{wait(400);}catch(InterruptedException e){
                Thread.currentThread().interrupt();throw new InterruptedIOException("Setup paused.");
            }
        }
    }
    private synchronized void leave(){running--;notifyAll();}
    private synchronized boolean reduce(){
        if(ceiling<2)return false;
        ceiling=Math.max(1,Math.min(ceiling-1,running-1));return true;
    }
    private void buildOne(File source,Path objects,List<String> base)throws IOException{
        Path target=objectPath(objects,source),ok=markPath(objects,source);
        Path tmp=objects.resolve(source.getName()+".part");
        List<String> args=new ArrayList<>(base);
        Collections.addAll(args,"-c",source.getAbsolutePath(),"-o",tmp.toString());
        Files.deleteIfExists(ok);
        for(int attempt=0;;attempt++){
            enter();
            try{
                Files.deleteIfExists(tmp);
                command.run(args,work.toFile(),source.getName(),300,this::stopped);
                check(object(tmp),"The compiler returned an incomplete object. Resume to retry.");
                Files.move(tmp,target,ATOMIC_MOVE,REPLACE_EXISTING);
                AtomicRecord.write(ok,stamp(source,target).getBytes(StandardCharsets.US_ASCII));
                return;
            }catch(CommandFailure err){
                if(attempt!=0||!(err.status==137||err.status==9||err.status==139)||!reduce())throw err;
            }finally{leave();}
        }
    }
    private static IOException failure(Throwable e){
        if(e instanceof IOException)return (IOException)e;
        return new IOException("An Android compiler worker stopped. Resume to try again.",e);
    }
    private void compile(Path kit,Path dir,Path objects,List<File> inputs)throws IOException{
        List<File> todo=new ArrayList<>();
        for(File source:inputs){
            active(this::stopped);
            if(!reuse(objects,source))todo.add(source);
        }
        times.put("reused",(long)(inputs.size()-todo.size()));
        if(todo.isEmpty()){tick("Compiling",COUNT,COUNT);return;}
        todo.sort(Comparator.comparingLong(File::length).reversed());
        List<String> base=clang(kit);
        Path header=work.resolve("common.pch");
        Files.deleteIfExists(header);
        tick("Preparing shared headers",COUNT-todo.size(),COUNT);
        long start=System.nanoTime();
        List<String> pch=new ArrayList<>(base);
        Collections.addAll(pch,MobileProfile.PCH_FLAGS);
        Collections.addAll(pch,"-x","c++-header",dir.resolve("lollipop_pch.h").toString(),"-o",header.toString());
        command.run(pch,work.toFile(),"header",240,this::stopped);
        check(regular(header)&&Files.size(header)>1024,"The compiler could not prepare its headers.");
        mark("headerMs",start);
        Collections.addAll(base,"-include-pch",header.toString());
        start=System.nanoTime();
        int max=Math.max(1,Math.min(5,Runtime.getRuntime().availableProcessors()));
        ExecutorService pool=Executors.newFixedThreadPool(max);
        CompletionService<File> completed=new ExecutorCompletionService<>(pool);
        boolean success=false;
        try{
            tick("Compiling",COUNT-todo.size(),COUNT);
            for(File f:todo)completed.submit(()->{buildOne(f,objects,base);return f;});
            for(int n=1;n<=todo.size();n++){
                try{completed.take().get();}
                catch(InterruptedException e){Thread.currentThread().interrupt();throw new InterruptedIOException("Setup paused.");}
                catch(ExecutionException e){throw failure(e.getCause());}
                tick("Compiling",COUNT-todo.size()+n,COUNT);
            }
            success=true;
        }finally{
            if(!success)abort.set(true);
            pool.shutdownNow();
            boolean interrupted=Thread.interrupted();
            while(!pool.isTerminated()){
                try{pool.awaitTermination(1,TimeUnit.SECONDS);}
                catch(InterruptedException e){interrupted=true;}
            }
            if(interrupted)Thread.currentThread().interrupt();
            Files.deleteIfExists(header);
        }
        mark("objectsMs",start);
    }
    File build()throws IOException{
        long begin=System.nanoTime(),start=begin;
        tick("Preparing the compiler",0,0);
        BuildKit.discard(work,"tmp");
        folder(work,"tmp");folder(work,"logs");
        Path kit=BuildKit.load(work,bin,assets,this::stopped);
        mark("kitMs",start);
        start=System.nanoTime();
        Path input=work.resolve("input.xex");
        File root=work.toFile(),resources=kit.toFile();
        MobileGenerator.Progress cb=new MobileGenerator.Progress(){
            public void update(String value)throws IOException{tick(value,0,0);}
            public boolean cancelled(){return stopped();}
        };
        boolean ready=MobileGenerator.verified(resources,root,cb);
        if(!ready){
            tick("Translating game code",0,0);
            generator.run(bin.toFile(),resources,root,input.toFile(),cb);
            check(MobileGenerator.verified(resources,root,cb),"Generated files changed. Resume to retry.");
        }
        mark("translationMs",start);
        times.put("reusedTranslation",ready?1L:0L);
        Path dir=work.resolve("android/generated/default"),objects=folder(work,"objects");
        File budget=MobileLink.prepare(resources,root);
        List<File> inputs=new ArrayList<>();
        inputs.add(dir.resolve("lollipop_init.cpp").toFile());
        for(int i=0;i<UNITS;i++)inputs.add(dir.resolve("lollipop_recomp."+i+".cpp").toFile());
        inputs.add(budget);
        compile(kit,dir,objects,inputs);
        tick("Linking the game",COUNT,COUNT);
        start=System.nanoTime();
        List<File> files=new ArrayList<>();
        for(File f:inputs)files.add(objectPath(objects,f).toFile());
        File output=work.resolve(MODULE).toFile();
        Files.deleteIfExists(output.toPath());
        List<String> link=MobileLink.arguments(resources,root,bin.toFile(),files,output);
        command.run(link,root,"link",240,this::stopped);
        MobileLink.validate(output);
        mark("linkMs",start);mark("compilerMs",begin);
        return output;
    }
}
