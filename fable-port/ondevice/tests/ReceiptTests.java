package io.candy.fableport;

import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

import static io.candy.fableport.SessionFiles.*;

/** Synthetic data only. No game, Android platform, signing material or native executable is used. */
public final class ReceiptTests {
    private static final String CARD="A0B1-1234", SECOND="BCDE-5678";
    private static final String RECIPE="a".repeat(64), UPDATE="b".repeat(64);
    private static int passed;
    private interface Task {void run() throws Exception;}
    private static void expect(boolean ok,String why){
        if(!ok)throw new AssertionError(why);
        passed++;
    }
    private static void reject(String why,Task task)throws Exception{
        try{task.run();}
        catch(IOException expected){passed++;return;}
        throw new AssertionError("Unexpected acceptance of "+why);
    }
    private static String hash(byte[] bytes)throws Exception{
        StringBuilder result=new StringBuilder();
        for(byte b:MessageDigest.getInstance("SHA-256").digest(bytes))
            result.append(String.format(Locale.ROOT,"%02x",b&255));
        return result.toString();
    }
    // Deliberately only a header and marker. Never load the fixture as a native object.
    private static byte[] fixture(int marker,boolean shared){
        byte[] b=new byte[120];
        b[0]=127;b[1]='E';b[2]='L';b[3]='F';b[4]=2;b[5]=1;b[6]=1;
        b[16]=(byte)(shared?3:1);b[18]=(byte)183;b[20]=1;b[110]=(byte)marker;
        return b;
    }
    private static boolean contains(Path p,byte[] expected)throws IOException{
        return Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)&&Arrays.equals(Files.readAllBytes(p),expected);
    }
    private static final class Area {
        final Path root,base,card,arm,tmp,exe,output,record;
        final byte[] input={7,5,1,6,2}, original=fixture(7,true), one=fixture(1,true), two=fixture(2,true);
        final Identity old;
        Area(Path root)throws Exception{
            this.root=Files.createDirectory(root);
            base=Files.createDirectory(root.resolve("private"));
            tmp=Files.createDirectory(root.resolve("cache"));
            card=SessionFiles.card(Files.createDirectory(root.resolve("external")));
            arm=card.resolve("arm64");
            Files.createDirectories(card.resolve("game/AshGame/Maps"));
            Files.createDirectory(card.resolve("game/Engine"));
            exe=Files.write(card.resolve("game/"+EXE),input);
            old=new Identity(hash(original),original.length,hash(input),input.length,"c".repeat(64),
                             false,BuildReceipt.layout(card.resolve("game")));
            Files.write(old.module(card),original);
            Files.writeString(arm.resolve("keep.txt"),"unrelated");
            Files.createDirectories(base.resolve("saves/player1"));
            Files.writeString(base.resolve("saves/player1/progress"),"untouched");
            output=Files.write(base.resolve("compiled.tmp"),one);
            record=base.resolve("bootstrap/build-"+CARD);
        }
        Identity publish()throws IOException{return BuildReceipt.publish(base,card,CARD,RECIPE,old,output);}
        Identity read()throws IOException{return BuildReceipt.read(base,CARD,RECIPE,old);}
        void intact()throws IOException{
            expect(contains(old.module(card),original),"Legacy module changed");
            expect("unrelated".equals(Files.readString(arm.resolve("keep.txt"))),"Other card data changed");
            expect("untouched".equals(Files.readString(base.resolve("saves/player1/progress"))),"Save changed");
            try(DirectoryStream<Path> temp=Files.newDirectoryStream(arm,"*.part")){
                expect(!temp.iterator().hasNext(),"Publication left partial output");
            }
        }
    }

    private static void receipts(Area f)throws Exception{
        expect(f.read()==f.old,"A fresh installation did not select the legacy identity");
        expect(BuildReceipt.installed(f.card,f.old),"Supported fixture not recognized");
        Identity first=f.publish();
        expect(first.localBuild&&first.title.equals(hash(f.one))&&first.titleBytes==f.one.length,"Wrong local identity");
        expect(contains(first.module(f.card),f.one),"Publication content");
        expect(f.read().title.equals(first.title),"Local identity missing");
        expect(BuildReceipt.read(f.base,SECOND,RECIPE,f.old)==f.old,"Card mismatch");
        expect(BuildReceipt.read(f.base,CARD,UPDATE,f.old)==f.old,"Compiler recipe mismatch");
        Identity other=new Identity(f.old.title,f.old.titleBytes,"f".repeat(64),f.old.exeBytes,f.old.cache,
                                    false,f.old.layout);
        expect(BuildReceipt.read(f.base,CARD,RECIPE,other)==other,"Executable mismatch");
        reject("invalid card name",()->BuildReceipt.read(f.base,"../other",RECIPE,f.old));
        reject("invalid recipe",()->BuildReceipt.read(f.base,CARD,"invalid",f.old));
        String valid=Files.readString(f.record);
        for(String bad:new String[]{"","xx".repeat(257),valid+"extra",valid.stripTrailing(),valid.replace("v1","v2"),
                valid.replace(CARD,SECOND),valid.replace(RECIPE,"bad"),valid.replace(first.title,"missing"),
                valid.replace("\n120\n","\n63\n"),valid.replace("\n120\n","\n268435457\n")}){
            Files.writeString(f.record,bad);
            expect(f.read()==f.old,"Malformed receipt selected a build");
        }
        Files.delete(f.record);
        Files.writeString(f.arm.resolve("build-"+CARD),valid);
        expect(f.read()==f.old,"Accepted a receipt supplied from the card");
        Files.writeString(f.record,valid);
        expect(f.publish().title.equals(first.title),"Idempotent publication");
        try(Lease ignore=new Lease(f.record.getParent())){
            reject("publishing during active session",f::publish);
        }
        Files.write(f.output,f.two);
        Identity next=BuildReceipt.publish(f.base,f.card,CARD,UPDATE,f.old,f.output);
        expect(!Files.exists(first.module(f.card))&&contains(next.module(f.card),f.two),"Failed old module retirement");
        expect(f.read()==f.old&&BuildReceipt.read(f.base,CARD,UPDATE,f.old).title.equals(next.title),"Old recipe survived");
        f.intact();
    }

    private static void rejectedChanges(Area f)throws Exception{
        Identity first=f.publish();
        String receipt=Files.readString(f.record);
        Files.write(f.exe,new byte[]{7,5,1,6,3});
        expect(!BuildReceipt.installed(f.card,f.old),"Same-length input corruption");
        reject("publishing on changed card",f::publish);
        reject("staging on changed card",()->prepare(f.base,f.card,CARD,first));
        Files.write(f.exe,f.input);
        Files.delete(f.card.resolve("game/Engine"));
        expect(!BuildReceipt.installed(f.card,f.old),"Missing Engine directory");
        Files.createDirectory(f.card.resolve("game/Engine"));
        Path maps=f.card.resolve("game/AshGame/Maps");
        Path marker=Files.createFile(maps.resolve(".nomedia"));
        expect(BuildReceipt.installed(f.card,f.old),"Android media marker invalidated install");
        Path extra=Files.writeString(maps.resolve("unknown.bin"),"extra");
        expect(!BuildReceipt.installed(f.card,f.old),"Unexpected file in game layout");
        reject("staging with unknown game file",()->prepare(f.base,f.card,CARD,first));
        expect("extra".equals(Files.readString(extra))&&Files.exists(marker),"Layout check changed files");
        Files.delete(marker);
        Files.delete(extra);
        Files.delete(maps);
        expect(!BuildReceipt.installed(f.card,f.old),"Missing nested game folder");
        reject("publication with missing game folder",f::publish);
        Files.createDirectory(maps);
        expect(BuildReceipt.installed(f.card,f.old),"Restored game layout not recognized");
        Files.write(f.output,new byte[63]);
        reject("too small compiler output",f::publish);
        Files.write(f.output,fixture(11,false));
        reject("object instead of ARM64 module",f::publish);
        Files.write(f.output,f.two);
        Path unrelated=f.arm.resolve("local-"+hash(f.two)+".so");
        Files.writeString(unrelated,"keep me");
        reject("foreign file at publication destination",f::publish);
        expect("keep me".equals(Files.readString(unrelated)),"Foreign destination overwritten");
        expect(contains(first.module(f.card),f.one)&&receipt.equals(Files.readString(f.record)),
               "Failed operation changed the previously committed pair");
        Files.delete(unrelated);
        Files.write(first.module(f.card),fixture(99,true));
        reject("unexpected build file on the card",()->prepare(f.base,f.card,CARD,first));
        Identity next=f.publish();
        expect(contains(first.module(f.card),fixture(99,true)),"Unexpected card content deleted");
        expect(contains(next.module(f.card),f.two),"Recovery publication failed");
        f.intact();
    }

    private static void sessions(Area f)throws Exception{
        Identity id=f.publish();
        Path probe=Files.createFile(f.tmp.resolve("probe"));
        boolean protectedFile=probe.toFile().setReadOnly()&&!probe.toFile().canWrite();
        probe.toFile().setWritable(true);
        if(!protectedFile){
            // A privileged Unix account can still write a file after chmod removes write access.
            reject("private staging without read-only protection",()->prepare(f.base,f.card,CARD,id));
            System.out.println("Read-only enforcement unavailable. Run unprivileged for claim tests.");
            f.intact();
            return;
        }
        String token=prepare(f.base,f.card,CARD,id);
        reject("different volume",()->claim(f.base,f.tmp,f.card,SECOND,token,id,true));
        reject("different module",()->claim(f.base,f.tmp,f.card,CARD,token,f.old,true));
        Path staged=f.base.resolve("native").resolve(id.title).resolve(MODULE);
        try(Session s=claim(f.base,f.tmp,f.card,CARD,token,id,true)){
            expect(s.module.equals(staged)&&!staged.toFile().canWrite()&&contains(staged,f.one),"Bad private staging");
            expect(s.user.equals(f.base.resolve("saves/player1")),"Persistent user folder");
            reject("overlapping prepare",()->prepare(f.base,f.card,CARD,id));
            reject("overlapping publication",f::publish);
        }
        reject("already consumed ticket",()->claim(f.base,f.tmp,f.card,CARD,token,id,true));
        String corrupt=prepare(f.base,f.card,CARD,id);
        expect(staged.toFile().setWritable(true),"Cannot alter test file");
        Files.write(staged,fixture(44,true));
        expect(staged.toFile().setReadOnly(),"Cannot protect altered test file");
        reject("damaged private module",()->{
            try(Session s=claim(f.base,f.tmp,f.card,CARD,corrupt,id,true)){}
        });
        String changed=prepare(f.base,f.card,CARD,id);
        expect(contains(staged,f.one),"Did not restage corrupted private module");
        Files.write(f.exe,new byte[]{7,5,1,6,4});
        reject("same-length executable change before claim",()->{
            try(Session s=claim(f.base,f.tmp,f.card,CARD,changed,id,true)){}
        });
        Files.write(f.exe,f.input);
        String valid=prepare(f.base,f.card,CARD,id);
        try(Session s=claim(f.base,f.tmp,f.card,CARD,valid,id,false)){
            expect(s.user.startsWith(f.tmp.resolve("sessions")),"Temporary session used real saves");
        }
        String legacy=prepare(f.base,f.card,CARD,f.old);
        try(Session previous=claim(f.base,f.tmp,f.card,CARD,legacy,f.old,true)){
            expect(contains(previous.module,f.original),"Legacy title no longer stages");
        }
        f.intact();
    }

    // Call only the production stages under test. This avoids packaging a compiler or game.
    private static void invoke(Method method,Object instance,Object... args)throws Exception{
        method.setAccessible(true);
        try{method.invoke(instance,args);}
        catch(InvocationTargetException e){
            if(e.getCause() instanceof IOException)throw (IOException)e.getCause();
            throw e;
        }
    }
    private static void unsupported(Area f)throws Exception{
        Identity known=f.publish();
        Path wrong=Files.write(f.tmp.resolve("unsupported"),new byte[]{7,5,1,6,3});
        BuildSession installer=new BuildSession(f.base,f.card,CARD,f.old,f.tmp,RECIPE,
            resource->{throw new AssertionError("Unverified input reached build tools");},
            ()->1,null,null,update->{});
        // Inject the empty workspace directly so a tiny fixture doesn't require 1.5 GiB free.
        java.lang.reflect.Field work=BuildSession.class.getDeclaredField("work");
        work.setAccessible(true);
        work.set(installer,f.tmp);
        try(FileChannel in=FileChannel.open(wrong)){
            reject("truncated executable",()->installer.executable(in,0,f.old.exeBytes-1));
            reject("range beyond disc",()->installer.executable(in,1,f.old.exeBytes));
            reject("unsupported disc revision",()->installer.executable(in,0,f.old.exeBytes));
        }
        expect(f.read().title.equals(known.title)&&contains(known.module(f.card),f.one),
            "Unsupported disc changed active build");
        expect(contains(f.exe,f.input),"Installed executable changed");
        f.intact();
    }
    private static void sourceTree(Path root)throws Exception{
        Path dir=Files.createDirectories(root.resolve("generated/default"));
        Files.createDirectory(dir.resolve("emitter"));
        for(String name:new String[]{"lollipop_init.cpp","lollipop_init.h","lollipop_funcs.h",
                "lollipop_pch.h","compat.h","emitter/fpu.h","emitter/vmx.h"})Files.writeString(dir.resolve(name),"fixture");
        for(int i=0;i<MobileBuilder.UNITS;i++){
            Files.writeString(dir.resolve("lollipop_funcs."+i+".h"),"header");
            Files.writeString(dir.resolve("lollipop_recomp."+i+".cpp"),"source");
        }
        Method verify=MobileGenerator.class.getDeclaredMethod("verifyTree",Path.class,MobileGenerator.Progress.class);
        int[] checks={0};
        MobileGenerator.Progress probe=new MobileGenerator.Progress(){
            public void update(String text){}
            public boolean cancelled(){checks[0]++;return false;}
        };
        reject("substituted private source files",()->invoke(verify,null,root,probe));
        expect(checks[0]>=MobileBuilder.UNITS,"Did not reach source verification");
        MobileGenerator.Progress pause=new MobileGenerator.Progress(){
            public void update(String text){}
            public boolean cancelled(){return ++checks[0]==4;}
        };
        checks[0]=0;
        try{
            invoke(verify,null,root,pause);
            throw new AssertionError("Source scan ignored pause");
        }catch(InterruptedIOException expected){expect(checks[0]==4,"Source scan did not stop promptly");}
        Files.writeString(dir.resolve("unexpected.cpp"),"other");
        checks[0]=0;
        reject("unexpected translation input",()->invoke(verify,null,root,probe));
        expect(checks[0]==0,"Unexpected source reached digest checks");
    }

    private static final class Jobs implements MobileBuilder.Report,MobileBuilder.Command {
        final int stopOn;
        int headers,built;
        volatile boolean paused;
        Jobs(int stopOn){this.stopOn=stopOn;}
        public void step(String stage,int count,int total){}
        public int workers(){return 1;}
        public boolean cancelled(){return paused;}
        public void run(List<String> cmd,File cwd,String name,long timeout,BuildKit.Stop stop)throws IOException{
            Path target=Path.of(cmd.get(cmd.lastIndexOf("-o")+1));
            if("header".equals(name)){headers++;Files.write(target,new byte[2048]);return;}
            if(++built==stopOn){
                Files.write(target,new byte[8]);
                paused=true;
                throw new InterruptedIOException("Synthetic pause");
            }
            Files.write(target,fixture(built,false));
        }
        void compile(Path work,String recipe,List<File> inputs,int expected)throws Exception{
            MobileBuilder builder=new MobileBuilder(work,work,recipe,null,this,this,null);
            Method compile=MobileBuilder.class.getDeclaredMethod("compile",Path.class,Path.class,Path.class,List.class);
            invoke(compile,builder,work,work,work.resolve("objects"),inputs);
            expect(built==expected&&headers==(expected==0?0:1),"Wrong number of jobs after resume");
            expect(builder.timings().get("reused")==inputs.size()-expected,"Wrong reuse count");
        }
    }
    private static void resume(Path work)throws Exception{
        Path objects=Files.createDirectories(work.resolve("objects"));
        Path keep=Files.writeString(objects.resolve("keep.txt"),"unrelated");
        Files.writeString(work.resolve("lollipop_pch.h"),"header");
        List<File> sources=new ArrayList<>();
        for(int i=1;i<=3;i++)sources.add(Files.writeString(work.resolve("unit"+i+".cpp"),"x".repeat(i)).toFile());
        Jobs first=new Jobs(2);
        try{
            first.compile(work,RECIPE,sources,-1);
            throw new AssertionError("Pause was ignored");
        }catch(InterruptedIOException paused){
            expect(first.paused&&first.built==2,"Worker did not stop on pause");
        }
        expect(!Files.exists(work.resolve("common.pch")),"Header left after pause");
        expect(!Files.exists(objects.resolve("unit2.cpp.ok"))&&!Files.exists(objects.resolve("unit2.cpp.o")),
            "Partial object was committed");
        new Jobs(0).compile(work,RECIPE,sources,2);
        new Jobs(0).compile(work,RECIPE,sources,0);
        Files.write(objects.resolve("unit3.cpp.o"),fixture(88,false));
        new Jobs(0).compile(work,RECIPE,sources,1);
        Files.writeString(objects.resolve("unit1.cpp.ok"),"incomplete");
        new Jobs(0).compile(work,RECIPE,sources,1);
        Files.writeString(sources.get(0).toPath(),"z");
        new Jobs(0).compile(work,RECIPE,sources,1);
        new Jobs(0).compile(work,UPDATE,sources,3);
        expect("unrelated".equals(Files.readString(keep)),"Resume deleted unrelated files");
    }
    private static Path put(Path root,String name)throws IOException{
        Path file=root.resolve(name);
        Files.createDirectories(file.getParent());
        return Files.writeString(file,name);
    }
    private static void scratch(Area f)throws Exception{
        Identity known=f.publish();
        Path storage=Files.createDirectory(f.base.resolve("installer"));
        Path work=Files.createDirectory(storage.resolve("work-"+RECIPE));
        String[] scratch={"input.xex","common.pch",MODULE,"kit/compiler/include/header.h","tmp/compiler.tmp",
            ".translate/game/default.xex",".adapt/generated/default/lollipop_init.cpp",
            "objects/lollipop_init.cpp.part","objects/lollipop_recomp.214.cpp.part","objects/stream_budget.cpp.part"};
        String[] kept={"objects/lollipop_init.cpp.o","objects/lollipop_init.cpp.ok",
            "objects/other.cpp.part","objects/lollipop_recomp.215.cpp.part",".adapt-old/keep","notes.txt"};
        for(String path:scratch)put(work,path);
        for(String path:kept)put(work,path);
        Path outside=put(storage,"keep.txt");
        reject("unlisted hidden folder cleanup",()->BuildKit.discard(work,".adapt-old"));
        reject("parent cleanup",()->BuildKit.discard(work,".."));
        BuildSession installer=new BuildSession(f.base,f.card,CARD,f.old,f.tmp,RECIPE,
            name->{throw new AssertionError("Unexpected tool access");},()->1,null,null,u->{});
        try(Lease ignored=new Lease(storage)){
            reject("overlapping installer",()->installer.run(p->{}));
            for(String path:scratch)expect(Files.exists(work.resolve(path)),"Cleanup ran while lease held");
        }
        // Simulate a process death before translation and a pause on the next attempt.
        boolean room=work.toFile().getUsableSpace()>=(1536L<<20);
        try{
            installer.run(progress->{
                for(String path:scratch)expect(Files.notExists(work.resolve(path)),"Stale work on resume "+path);
                put(work,"android/generated/default/lollipop_init.cpp");
                for(String path:scratch)put(work,path);
                expect(installer.cancel(),"Pause refused");
                BuildKit.active(installer);
            });
            throw new AssertionError("Paused install proceeded");
        }catch(InterruptedIOException paused){
            expect(installer.paused(),"Pause not recorded");
            expect(Files.isRegularFile(work.resolve("android/generated/default/lollipop_init.cpp")),
                "Translation lost on pause");
        }catch(IOException lowSpace){
            // Tiny CI filesystems may reject the real reserve. Cleanup must still precede it.
            if(room||!lowSpace.getMessage().startsWith("Free "))throw lowSpace;
        }
        for(String path:scratch)expect(Files.notExists(work.resolve(path)),"Scratch not reclaimed "+path);
        for(String path:kept)expect(path.equals(Files.readString(work.resolve(path))),"Unexpected cleanup "+path);
        Path collision=put(work,".adapt");
        reject("unexpected file at temporary folder path",()->BuildKit.discard(work,".adapt"));
        expect(".adapt".equals(Files.readString(collision)),"File mistaken for a temporary folder");
        expect("keep.txt".equals(Files.readString(outside)),"Touched another folder");
        expect(f.read().title.equals(known.title)&&contains(known.module(f.card),f.one),"Cleanup changed active build");
        f.intact();
    }
    public static void main(String[] args)throws Exception{
        Path root=Files.createDirectory(Path.of(args[0]));
        receipts(new Area(root.resolve("receipts")));
        rejectedChanges(new Area(root.resolve("rejected")));
        sessions(new Area(root.resolve("sessions")));
        unsupported(new Area(root.resolve("unsupported")));
        sourceTree(root.resolve("android"));
        resume(root.resolve("resume"));
        scratch(new Area(root.resolve("scratch")));
        System.out.println("PASS "+passed+" synthetic receipt, session and build checks");
    }
}
