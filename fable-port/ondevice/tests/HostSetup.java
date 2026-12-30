package io.candy.fableport;

import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static java.nio.file.StandardOpenOption.READ;

/** Host test uses only a local, supported disc selected by its owner. Never loads native game code. */
public final class HostSetup {
    public static void main(String[] args)throws Exception{
        Path home=Paths.get(args[0]).toAbsolutePath(),tools=Paths.get(args[1]),cli=Paths.get(args[2]),iso=Paths.get(args[3]);
        Path privateRoot=Files.createDirectories(home.resolve("p"));
        Path sd=Files.createDirectories(home.resolve("sd"));
        Path card=SessionFiles.card(sd);
        Path temp=Files.createDirectories(home.resolve("cache"));
        String volume="0000-1111";
        String recipe=BuildInfo.RECIPE;
        SessionFiles.Identity old=new SessionFiles.Identity(BuildInfo.TITLE_SHA,BuildInfo.TITLE_LENGTH,
                BuildInfo.XEX_SHA,BuildInfo.XEX_LENGTH,BuildInfo.CACHE_KEY);
        String mode=args[4];
        int workers=Integer.parseInt(args[5]);
        long start=System.nanoTime();
        long[] last={-1,-1};
        AtomicInteger compilerJobs=new AtomicInteger();
        BuildSession[] holder=new BuildSession[1];
        MobileBuilder.Command real=HostBuild.host(tools);
        MobileBuilder.Command runner=(cmd,dir,name,limit,stop)->{
            if(name.endsWith(".cpp"))compilerJobs.incrementAndGet();
            real.run(cmd,dir,name,limit,stop);
        };
        if(mode.equals("fresh")&&Files.exists(card.resolve("game")))throw new AssertionError("Fresh workspace needed");
        BuildSession run=new BuildSession(privateRoot,card,volume,old,home.resolve("bin"),recipe,
            n->Files.newInputStream(home.resolve("assets").resolve(n)),()->workers,runner,
            (bin,kit,work,input,cb)->{
                Path stage=work.toPath().resolve("guest");
                BuildKit.discard(work.toPath(),"guest");
                Files.createDirectories(stage.resolve("game"));
                Files.copy(input.toPath(),stage.resolve("game/default.xex"));
                Files.copy(kit.toPath().resolve("generator/lollipop_manifest.toml"),stage.resolve("lollipop_manifest.toml"));
                cb.update("Translating game code");
                ProcessBuilder builder=new ProcessBuilder(cli.toString(),"codegen",stage.resolve("lollipop_manifest.toml").toString());
                builder.environment().remove("LC_CG_BASELINE");
                builder.directory(stage.toFile()).redirectErrorStream(true).redirectOutput(stage.resolve("generation.log").toFile());
                Process p=builder.start();
                try{
                    if(!p.waitFor(180,java.util.concurrent.TimeUnit.SECONDS)||p.exitValue()!=0)throw new IOException("Host generation failed");
                }catch(InterruptedException e){throw new InterruptedIOException();}
                finally{if(p.isAlive())p.destroyForcibly();}
                File ready=MobileGenerator.adapt(stage.resolve("generated/default").toFile(),kit,work,cb);
                BuildKit.discard(work.toPath(),"guest");
                return ready;
            },u->{
                long ms=(System.nanoTime()-start)/1_000_000;
                if(u.permille<last[0]||u.permille>1000)throw new AssertionError("Progress invalid");
                last[0]=u.permille;
                if(ms-last[1]>=15000||last[1]==-1||u.finishing){
                    System.out.println(ms+" ms  "+u.permille+" / 1000  "+u.label.replace('\n',' '));last[1]=ms;
                }
                if(mode.equals("pause")&&compilerJobs.get()>=4)holder[0].cancel();
            });
        holder[0]=run;
        try{
            run.run(mode.equals("fresh")||mode.equals("iso")?progress->{
                try(FileChannel source=FileChannel.open(iso,READ)){
                    IsoImport.Result result=IsoImport.run(source,card,privateRoot,volume,progress);
                    System.out.println("ISO "+result.outcome+" copied "+result.copiedBytes+" bytes.");
                }
            }:null);
        }catch(InterruptedIOException paused){
            if(!mode.equals("pause")||!run.paused()||compilerJobs.get()<4)throw paused;
            System.out.println("PASS requested pause and all workers drained.");return;
        }
        if(mode.equals("pause"))throw new AssertionError("Pause request ignored");
        SessionFiles.Identity selected=BuildReceipt.read(privateRoot,volume,recipe,old);
        if(!selected.localBuild||BuildReceipt.read(privateRoot,"0000-2222",recipe,old).localBuild)
            throw new AssertionError("Per-card receipt");
        String ticket=SessionFiles.prepare(privateRoot,card,volume,selected);
        long ready=(System.nanoTime()-start)/1_000_000;
        System.out.println("Ready "+ready+" ms, jobs "+compilerJobs.get()+"  "+selected.title);
        if(mode.equals("fresh")&&compilerJobs.get()!=217)throw new AssertionError("Unexpected reuse");
        try(SessionFiles.Session staged=SessionFiles.claim(privateRoot,temp,card,volume,ticket,selected,true)){
            if(!BuildReceipt.hash(staged.module).equals(selected.title))throw new AssertionError("Bad staging");
            MobileLink.validate(staged.module.toFile());
        }
        System.out.println(Files.readString(privateRoot.resolve("last-build.txt")));
        Files.writeString(home.resolve("host-"+mode+".txt"),"readyMs="+ready+"\njobs="+compilerJobs.get()+"\nsha256="+selected.title+"\n");
        System.out.println("PASS app-private receipt, card output, session claim and ARM64 ABI without executing title");
    }
}
