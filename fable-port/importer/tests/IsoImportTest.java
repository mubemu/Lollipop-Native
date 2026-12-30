package io.candy.fableport;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.stream.Stream;
import static java.nio.file.StandardOpenOption.*;

public final class IsoImportTest {
    private static final long MB=1048576;
    static int refusals;
    private final Path image,card,privateDir;
    IsoImportTest(Path root,Path iso,String id)throws IOException {
        Path run=Files.createDirectory(root.resolve(id));
        card=Files.createDirectory(run.resolve("sd"));
        privateDir=Files.createDirectory(run.resolve("private"));
        image=iso;
    }
    static void need(boolean ok,String msg){if(!ok)throw new AssertionError(msg);}
    interface Checked {void run() throws Exception;}
    static void refuse(Checked c)throws Exception{
        try {c.run();} catch(IOException expected){refusals++;return;}
        throw new AssertionError("Unexpected acceptance");
    }
    static long used(Path root)throws IOException {
        if(!Files.exists(root))return 0;
        long n=0;
        try(Stream<Path> paths=Files.walk(root)){
            for(Path p:(Iterable<Path>)paths::iterator)if(Files.isRegularFile(p))n+=Files.size(p);
        }
        return n;
    }
    static String digest(Path p)throws Exception {
        return Disc.hex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(p)));
    }
    static void mutate(Path file,long at)throws IOException {
        try(FileChannel f=FileChannel.open(file,READ,WRITE)){
            ByteBuffer v=ByteBuffer.allocate(1);
            need(f.read(v,at)==1,"fixture read");
            v.put(0,(byte)(v.get(0)^32));v.rewind();
            need(f.write(v,at)==1,"fixture write");
        }
    }
    Path stage()throws IOException {
        try(Stream<Path> dir=Files.list(card.resolve(".fable-import"))){return dir.findFirst().orElseThrow();}
    }
    IsoImport.Result run(IsoImport.Progress p)throws Exception {
        long[] last={-1,-1};
        try(FileChannel in=FileChannel.open(image,READ)){
            return IsoImport.run(in,card,privateDir,"FFFF-0000",(s,at,total,n,c)->{
                need(s.ordinal()>=last[0] && n>=0 && n<=c && c==3,"bad progress stage");
                need(at>=0&&total>0&&at<=total&& (last[0]!=s.ordinal()||at>=last[1]),"bad progress bytes");
                last[0]=s.ordinal();last[1]=at;
                return p==null || p.proceed(s,at,total,n,c);
            });
        }
    }
    void normal()throws Exception {
        Files.createDirectory(card.resolve("game"));
        IsoImport.Result r=run(null);
        need(r.outcome==IsoImport.Outcome.INSTALLED && r.copiedBytes==IsoIndex.GAME_BYTES,"fresh install");
        Path game=card.resolve("game");
        need(used(card)==IsoIndex.GAME_BYTES && Files.isDirectory(game.resolve("Engine/Empty")),"missing empty tree");
        need(digest(game.resolve("default.xex")).equals(Disc.DIGEST),"wrong executable");
        Path movie=game.resolve("AshGame/Movies/logo.bin");
        FileTime previous=Files.getLastModifiedTime(movie);
        IsoImport.Result again=run((phase,a,b,n,c)->{
            need(phase!=IsoImport.Phase.COPY_ASSETS,"duplicate import");
            return true;
        });
        need(again.outcome==IsoImport.Outcome.VERIFIED_EXISTING && again.copiedBytes==0 &&
                Files.getLastModifiedTime(movie).equals(previous) && used(card)==IsoIndex.GAME_BYTES,"replaced existing data");
        mutate(movie,12345);
        String changed=digest(movie);
        refuse(()->run(null));
        need(changed.equals(digest(movie))&&used(card)==IsoIndex.GAME_BYTES,"rewrote changed content");
    }
    void interrupted()throws Exception {
        try {
            run((phase,n,total,k,count)->phase!=IsoImport.Phase.COPY_ASSETS||n<8*MB);
            throw new AssertionError("cancel did not stop");
        } catch(InterruptedIOException expected){}
        long earlier=used(card);
        need(!Files.exists(card.resolve("game")) && earlier>=8*MB && earlier<IsoIndex.GAME_BYTES,"partial visible");
        Path partial=stage().resolve("AshGame/Movies/logo.bin");
        long prefix=Files.size(partial);
        mutate(partial,8);
        refuse(()->run(null));
        need(Files.size(partial)==prefix && used(card)==earlier,"unverified prefix extended");
        mutate(partial,8);
        IsoImport.Result loaded=run(null);
        need(loaded.outcome==IsoImport.Outcome.RESUMED && earlier+loaded.copiedBytes==IsoIndex.GAME_BYTES,
             "incorrect resume accounting");
        need(used(card)==IsoIndex.GAME_BYTES&&Files.exists(card.resolve("game/default.xex")),"duplicate copy");
    }
    void race()throws Exception {
        Path existing=card.resolve("game");
        refuse(()->run((phase,n,total,k,count)->{
            if(phase==IsoImport.Phase.PUBLISH)Files.write(Files.createDirectory(existing).resolve("unrelated"),new byte[]{7});
            return true;
        }));
        need(Arrays.equals(Files.readAllBytes(existing.resolve("unrelated")),new byte[]{7}),"replaced another install");
        long size=used(card);
        refuse(()->run(null));
        need(used(card)==size,"copied beside a foreign install");
    }
    void changedInStage()throws Exception {
        refuse(()->run((phase,n,total,k,count)->{
            if(phase==IsoImport.Phase.VERIFY_ASSETS && n==0)mutate(stage().resolve("AshGame/Sample.bin"),100);
            return true;
        }));
        need(!Files.exists(card.resolve("game")),"damaged candidate published");
    }
    void unknown()throws Exception {
        Path unknown=Files.createDirectory(card.resolve(".fable-import")).resolve("file");
        Files.write(unknown,new byte[]{1,3});
        refuse(()->run(null));
        need(used(card)==2&&Files.exists(unknown),"foreign staging touched");
    }
    void concurrent()throws Exception {
        refuse(()->run((phase,n,total,k,count)->{
            if(phase==IsoImport.Phase.INDEX && n==0){
                try {refuse(()->run(null));} catch(Exception e){throw new AssertionError(e);}
                return false;
            }
            return true;
        }));
        need(used(card)==0,"concurrent mutation");
    }
    static void corrupt(Path root,Path original)throws Exception {
        Path copy=Files.copy(original,root.resolve("bad-input.bin"));
        IsoImportTest t=new IsoImportTest(root,copy,"corrupt");
        for(long p:new long[]{50*2048+125,12*MB-1,40*2048+14,41*2048+14}){
            mutate(copy,p);
            refuse(()->t.run(null));
            need(used(t.card)==0 && !Files.exists(t.card.resolve("game")),"damaged source staged");
            mutate(copy,p);
        }
    }
    public static void main(String[] args)throws Exception{
        Path root=Paths.get(args[0]);
        Path original=root.resolve("synthetic.bin");
        need(IsoIndex.IMAGE_BYTES==12*MB&&Files.size(original)==12*MB,"synthetic fixtures only");
        FileTime time=Files.getLastModifiedTime(original);
        String hash=digest(original);
        new IsoImportTest(root,original,"normal").normal();
        new IsoImportTest(root,original,"resume").interrupted();
        new IsoImportTest(root,original,"race").race();
        new IsoImportTest(root,original,"unknown").unknown();
        new IsoImportTest(root,original,"stage").changedInStage();
        new IsoImportTest(root,original,"concurrent").concurrent();
        corrupt(root,original);
        need(time.equals(Files.getLastModifiedTime(original))&&hash.equals(digest(original)),"source changed");
        System.out.println("PASS synthetic install, reuse, empty directories, verified resume and "+refusals+" rejected cases");
    }
}
