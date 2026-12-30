package io.candy.fableport;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Converts the installer's verified executable to the same source ABI as title/adapt.py. */
final class MobileGenerator {
    private MobileGenerator() {}

    interface Progress {
        void update(String text) throws IOException;
        boolean cancelled();
    }

    private static final int UNITS=215, MAPPINGS=51385;
    private static final long EXE_SIZE=20561920;
    private static final String EXE_SHA="a687f47d537b011600146c665e59f5d2b4d4243284799d84fee7da45cdd2df26";
    private static final String KIT_SHA="0c7f9ca9c54fa5470c5e5c22b96758e285c6e37c25611042542f8c9c3c4d68ef";
    private static final String SOURCE_SHA="257c53c381655758136cb002cd9a1ee858efcef2bed5c2a688efd61692c37127";
    private static final String MANIFEST="lollipop_manifest.toml";
    private static final String[] ASSETS={MANIFEST,"compat.h","fpu.h","vmx.h","pch.in","init.in"};
    private static final String[] LAYOUT={"IMAGE_BASE","IMAGE_SIZE","CODE_BASE","CODE_SIZE","THUNK_RESERVE_SIZE"};
    private static final String[] GENERATED={"lollipop_init.h","lollipop_funcs.h","lollipop_pch.h","lollipop_init.cpp"};
    private static final String[] AUX={"lollipop_register.cpp","codegen.build.stamp","codegen.d",
                                        "codegen.mmio.json","codegen.partition.json","codegen.stamp","sources.cmake"};
    private static final String[][] REPLACEMENTS={
        {".Compare<",".compare<"}, {".Compare(",".compare("}, {".SetFromMask(",".setFromMask("},
        {"ctx.fpscr.DisableFlushMode()","ctx.fpscr.disableFlushMode()"},
        {"ctx.fpscr.DisableFlushModeUnconditional()","title_abi::clear_flush(ctx.fpscr)"},
        {"ctx.fpscr.LoadFromHost()","title_abi::from_host(ctx.fpscr)"},
        {"ctx.fpscr.StoreToHost(","ctx.fpscr.storeFromGuest("},
        {"ctx.fpscr.SetFlushMode(ctx.vscr.nj)","title_abi::set_flush(ctx.fpscr,title_abi::vector_nj(ctx))"},
        {"ctx.vscr.nj)","title_abi::vector_nj(ctx))"}, {"ctx.vscr.sat |=","ctx.vscr_sat |="}
    };

    private static String body(int i){return "lollipop_recomp."+i+".cpp";}
    private static String header(int i){return "lollipop_funcs."+i+".h";}
    private static void need(boolean value,String reason)throws IOException{
        if(!value)throw new IOException(reason);
    }
    private static void check(Progress cb)throws IOException{
        if(Thread.currentThread().isInterrupted() || (cb!=null && cb.cancelled()))
            throw new InterruptedIOException("Game preparation paused.");
    }
    private static void post(Progress cb,String text)throws IOException{
        check(cb);
        if(cb!=null)cb.update(text);
    }
    private static MessageDigest sha(){
        try{return MessageDigest.getInstance("SHA-256");}
        catch(NoSuchAlgorithmException missing){throw new AssertionError(missing);}
    }
    private static String hex(byte[] bytes){
        String alphabet="0123456789abcdef";
        StringBuilder s=new StringBuilder(bytes.length*2);
        for(byte b:bytes)s.append(alphabet.charAt((b&255)>>>4)).append(alphabet.charAt(b&15));
        return s.toString();
    }
    private static String identity(TreeMap<String,byte[]> hashes){
        MessageDigest sha=sha();
        for(Map.Entry<String,byte[]> item:hashes.entrySet()){
            sha.update(item.getKey().getBytes(StandardCharsets.UTF_8));
            sha.update((byte)0);
            sha.update(item.getValue());
        }
        return hex(sha.digest());
    }
    private static Path directory(File file)throws IOException{
        Path p=file.toPath().toAbsolutePath().normalize();
        need(Files.isDirectory(p,NOFOLLOW_LINKS),"Missing private setup directory.");
        return p.toRealPath();
    }
    private static long size(Path file,long limit)throws IOException{
        BasicFileAttributes s=Files.readAttributes(file,BasicFileAttributes.class,NOFOLLOW_LINKS);
        need(s.isRegularFile() && s.size()>0 && s.size()<=limit,"Invalid setup file "+file.getFileName()+".");
        return s.size();
    }
    private static byte[] bytes(Path file)throws IOException{
        int count=(int)size(file,4*1024*1024);
        byte[] data=new byte[count];
        try(DataInputStream in=new DataInputStream(Files.newInputStream(file,NOFOLLOW_LINKS))){
            in.readFully(data);
            need(in.read()==-1,"Setup input changed while reading.");
        }
        return data;
    }
    private static String text(Path file)throws IOException{
        return new String(bytes(file),StandardCharsets.UTF_8);
    }
    private static void inventory(Path dir,Collection<String> names,String... subdirs)throws IOException{
        need(Files.isDirectory(dir,NOFOLLOW_LINKS),"Missing setup folder.");
        Set<String> files=new HashSet<>(names),folders=new HashSet<>(Arrays.asList(subdirs));
        try(DirectoryStream<Path> entries=Files.newDirectoryStream(dir)){
            for(Path entry:entries){
                String base=entry.getFileName().toString();
                if(folders.remove(base))need(Files.isDirectory(entry,NOFOLLOW_LINKS),"Invalid setup folder.");
                else{
                    need(files.remove(base),"Unexpected file in setup output.");
                    size(entry,4*1024*1024);
                }
            }
        }
        need(files.isEmpty() && folders.isEmpty(),"Incomplete setup output.");
    }
    private static Path assets(File kit)throws IOException{
        Path inputs=directory(kit).resolve("generator");
        inventory(inputs,Arrays.asList(ASSETS));
        TreeMap<String,byte[]> hashes=new TreeMap<>();
        for(String name:ASSETS)hashes.put(name,sha().digest(bytes(inputs.resolve(name))));
        need(KIT_SHA.equals(identity(hashes)),"The setup tools do not match this app. Reinstall the APK.");
        return inputs;
    }
    private static List<String> names(){
        List<String> result=new ArrayList<>(Arrays.asList(GENERATED));
        for(int i=0;i<UNITS;i++){result.add(body(i));result.add(header(i));}
        return result;
    }
    private static void layout(Path android)throws IOException{
        inventory(android,Collections.emptyList(),"generated");
        inventory(android.resolve("generated"),Collections.emptyList(),"default");
        Path output=android.resolve("generated/default");
        List<String> files=names();
        files.add("compat.h");
        inventory(output,files,"emitter");
        inventory(output.resolve("emitter"),Arrays.asList("fpu.h","vmx.h"));
    }
    private static void verifyTree(Path android,Progress cb)throws IOException{
        layout(android);
        Path output=android.resolve("generated/default");
        List<String> files=names();
        Collections.addAll(files,"compat.h","emitter/fpu.h","emitter/vmx.h");
        TreeMap<String,byte[]> hashes=new TreeMap<>();
        for(String name:files){
            check(cb);
            hashes.put(name,sha().digest(bytes(output.resolve(name))));
        }
        need(SOURCE_SHA.equals(identity(hashes)),"Game translation does not match the supported version.");
    }
    static boolean verified(File kit,File workspace)throws IOException{
        return verified(kit,workspace,null);
    }
    static boolean verified(File kit,File workspace,Progress cb)throws IOException{
        try{
            check(cb);
            assets(kit);
            verifyTree(directory(workspace).resolve("android"),cb);
            return true;
        }catch(InterruptedIOException paused){throw paused;}
        catch(IOException bad){return false;}
    }

    private static String pch(Path raw,Path kit)throws IOException{
        String old=text(raw.resolve("lollipop_pch.h")), result=text(kit.resolve("pch.in"));
        need(old.contains("#define REX_SHIM_HEAP 0"),"Unsupported heap configuration.");
        for(String key:LAYOUT){
            Matcher match=Pattern.compile("(?m)^#define REX_"+key+" (0x[0-9A-Fa-f]+)ull$").matcher(old);
            need(match.find(),"Missing image layout.");
            result=result.replace("@"+key+"@",match.group(1));
            need(!match.find(),"Ambiguous image layout.");
        }
        return result;
    }

    private static String init(Path raw,Path kit)throws IOException{
        String old=text(raw.resolve("lollipop_init.cpp"));
        need(!old.contains("RegisterRecompiledModules"),"Multiple executable modules are unsupported.");
        Matcher flags=Pattern.compile("(?m)^[ \\t]*\\.(\\w+) = (true|false),").matcher(old);
        Set<String> actual=new HashSet<>();
        while(flags.find()){
            need("false".equals(flags.group(2)) && actual.add(flags.group(1)),"Unsupported register profile.");
        }
        need(actual.equals(new HashSet<>(Arrays.asList("skip_lr","ctr_as_local","xer_as_local",
                "reserved_as_local","skip_msr","cr_as_local","non_argument_as_local","non_volatile_as_local"))),
             "Unknown register profile.");
        int end=old.indexOf("kPPCCallUsage[]");
        Matcher row=Pattern.compile("(?m)^[ \\t]*\\{\\s*(0x[0-9A-Fa-f]+),\\s*(\\w+)\\s*\\},").matcher(old);
        if(end>=0)row.region(0,end);
        int count=0;
        long last=-1;
        StringBuilder table=new StringBuilder(1600000);
        while(row.find()){
            String address=row.group(1);
            need(address.length()<=10,"Invalid guest address.");
            long value=Long.parseLong(address.substring(2),16);
            need(value>last && value%4==0 && count<MAPPINGS,"Invalid function table.");
            last=value;
            table.append("\t{ ").append(address).append(", ").append(row.group(2)).append(" },\n");
            count++;
        }
        need(count==MAPPINGS,"Incomplete function table.");
        return text(kit.resolve("init.in")).replace("@FUNCTIONS@",table);
    }

    // Only these generated trees under the app's private workspace are disposable.
    private static void clear(Path base,String leaf)throws IOException{
        need(leaf.equals(".translate")||leaf.equals(".adapt")||leaf.equals("android"),"Invalid stage.");
        Path path=base.resolve(leaf);
        if(!Files.exists(path,NOFOLLOW_LINKS))return;
        need(Files.isDirectory(path,NOFOLLOW_LINKS),"Invalid setup folder.");
        Files.walkFileTree(path,new SimpleFileVisitor<Path>(){
            @Override public FileVisitResult visitFile(Path file,BasicFileAttributes s)throws IOException{
                need(s.isRegularFile(),"Unexpected entry in private setup folder.");
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult postVisitDirectory(Path dir,IOException problem)throws IOException{
                if(problem!=null)throw problem;
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }
    private static void save(Path output,String name,String body)throws IOException{
        Files.write(output.resolve(name),body.getBytes(StandardCharsets.UTF_8),StandardOpenOption.CREATE_NEW);
    }
    private static void confirmDisposable(Path android)throws IOException{
        // A partial generated tree can be repaired, but a foreign file is never removed.
        Path dir=android.resolve("generated/default");
        Set<Path> folders=new HashSet<>(Arrays.asList(android,dir.getParent(),dir,dir.resolve("emitter")));
        Set<Path> leaves=new HashSet<>();
        for(String name:names())leaves.add(dir.resolve(name));
        for(String name:new String[]{"compat.h","emitter/fpu.h","emitter/vmx.h"})leaves.add(dir.resolve(name));
        Files.walkFileTree(android,new SimpleFileVisitor<Path>(){
            @Override public FileVisitResult preVisitDirectory(Path path,BasicFileAttributes s)throws IOException{
                need(folders.contains(path),"Unexpected folder in generated code.");
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFile(Path file,BasicFileAttributes s)throws IOException{
                need(s.isRegularFile() && leaves.contains(file),"Unexpected file in generated code.");
                return FileVisitResult.CONTINUE;
            }
        });
    }

    static File adapt(File rawDefault,File kit,File workspace,Progress cb)throws IOException{
        check(cb);
        Path root=directory(workspace), raw=directory(rawDefault), inputs=assets(kit);
        Path android=root.resolve("android"), stage=root.resolve(".adapt");
        need(!raw.startsWith(stage) && !raw.startsWith(android) && !inputs.startsWith(stage)
                && !inputs.startsWith(android),"Conflicting generator folders.");
        List<String> all=names();
        Collections.addAll(all,AUX);
        inventory(raw,all);
        if(Files.exists(android,NOFOLLOW_LINKS))confirmDisposable(android);
        clear(root,".adapt");
        Files.createDirectory(stage);
        try{
            Path out=Files.createDirectories(stage.resolve("generated/default"));
            Files.createDirectory(out.resolve("emitter"));
            Files.copy(inputs.resolve("compat.h"),out.resolve("compat.h"));
            for(String name:new String[]{"fpu.h","vmx.h"})
                Files.copy(inputs.resolve(name),out.resolve("emitter/"+name));
            for(String name:new String[]{"lollipop_init.h","lollipop_funcs.h"})
                Files.copy(raw.resolve(name),out.resolve(name));
            post(cb,"Preparing the game function table");
            save(out,"lollipop_pch.h",pch(raw,inputs));
            save(out,"lollipop_init.cpp",init(raw,inputs));
            for(int i=0;i<UNITS;i++){
                check(cb);
                Files.copy(raw.resolve(header(i)),out.resolve(header(i)));
                String translated=text(raw.resolve(body(i)));
                need(!translated.contains("mtvscr"),"Unsupported vector instruction.");
                for(String[] pair:REPLACEMENTS)translated=translated.replace(pair[0],pair[1]);
                need(!translated.contains("ctx.vscr."),"Unsupported vector state.");
                save(out,body(i),translated);
                if(i==0 || i%8==7 || i==UNITS-1)
                    post(cb,"Preparing ARM64 sources  "+(i+1)+" / "+UNITS);
            }
            post(cb,"Checking translated game code");
            verifyTree(stage,cb);
            check(cb);
            if(Files.exists(android,NOFOLLOW_LINKS)){
                confirmDisposable(android);
                clear(root,"android");
            }
            Files.move(stage,android,StandardCopyOption.ATOMIC_MOVE);
            return android.toFile();
        }finally{
            clear(root,".adapt");
        }
    }

    private static void copyExecutable(Path source,Path to,Progress cb)throws IOException{
        need(size(source,EXE_SIZE)==EXE_SIZE,"This game executable is not supported.");
        MessageDigest digest=sha();
        byte[] buffer=new byte[262144];
        long copied=0;
        try(InputStream in=Files.newInputStream(source,NOFOLLOW_LINKS);
            OutputStream out=Files.newOutputStream(to,StandardOpenOption.CREATE_NEW)){
            for(int n;(n=in.read(buffer))!=-1;){
                check(cb);
                copied+=n;
                need(n>0 && copied<=EXE_SIZE,"The game executable changed during setup.");
                digest.update(buffer,0,n);
                out.write(buffer,0,n);
            }
        }
        need(copied==EXE_SIZE && EXE_SHA.equals(hex(digest.digest())),
              "Choose the supported Xbox 360 disc image.");
    }

    private static String phase(Path log)throws IOException{
        if(!Files.isRegularFile(log,NOFOLLOW_LINKS))return "";
        try(RandomAccessFile read=new RandomAccessFile(log.toFile(),"r")){
            int n=(int)Math.min(65536L,read.length());
            read.seek(Math.max(0L,read.length()-n));
            byte[] tail=new byte[n];
            read.readFully(tail);
            String data=new String(tail,StandardCharsets.UTF_8);
            for(String s:new String[]{"Write","Validate","Merge","GapFill","Discover","Scan","Register"})
                if(data.contains("default.xex: "+s))return "  /  "+s;
        }
        return "";
    }
    private static void translate(Path exe,Path dir,Progress cb)throws IOException{
        Path log=dir.resolve("translate.log");
        ProcessBuilder command=new ProcessBuilder(exe.toString(),"codegen",dir.resolve(MANIFEST).toString());
        command.directory(dir.toFile()).redirectErrorStream(true).redirectOutput(log.toFile());
        Map<String,String> env=command.environment();
        env.remove("LC_CG_BASELINE");
        env.put("LC_BUILD_PULSE","1");
        env.put("NO_COLOR","1");
        env.put("LC_ALL","C");
        env.put("LANG","C");
        env.put("TZ","UTC");
        env.put("LD_LIBRARY_PATH",exe.getParent().toString());
        env.put("HOME",dir.toString());
        env.put("TMPDIR",dir.toString());
        long start=System.nanoTime(),next=0;
        post(cb,"Translating game code");
        Process child;
        try{child=command.start();}
        catch(IOException|SecurityException e){
            throw new IOException("Android couldn't start the translator. Check internal storage and reinstall the full APK if needed.",e);
        }
        boolean interrupted=false;
        try{
            child.getOutputStream().close();
            while(!child.waitFor(300,TimeUnit.MILLISECONDS)){
                check(cb);
                long seconds=TimeUnit.NANOSECONDS.toSeconds(System.nanoTime()-start);
                need(seconds<1800,"Translation took too long. Retry game setup.");
                if(seconds>=next){
                    post(cb,"Translating game code"+phase(log)+"  /  "+seconds+" s");
                    next=seconds+2;
                }
            }
            check(cb);
            need(child.exitValue()==0,"Translation stopped (code "+child.exitValue()+"). Retry game setup.");
        }catch(InterruptedException e){
            interrupted=true;
            throw new InterruptedIOException("Game preparation paused.");
        }finally{
            if(child.isAlive()){
                child.destroyForcibly();
                while(child.isAlive())try{child.waitFor();}
                catch(InterruptedException e){interrupted=true;}
            }
            if(interrupted)Thread.currentThread().interrupt();
        }
    }

    static File run(File nativeDir,File kit,File workspace,File installedXex,Progress cb)throws IOException{
        Path root=directory(workspace),inputs=assets(kit);
        Path scratch=root.resolve(".translate");
        Path source=installedXex.toPath().toAbsolutePath().normalize();
        need(!source.startsWith(scratch) && !inputs.startsWith(scratch),"Conflicting generator input.");
        check(cb);
        clear(root,".translate");
        Files.createDirectory(scratch);
        try{
            post(cb,"Checking the installed game");
            Path game=Files.createDirectory(scratch.resolve("game"));
            copyExecutable(source,game.resolve("default.xex"),cb);
            if(Files.isDirectory(root.resolve("android"),NOFOLLOW_LINKS)){
                if(verified(kit,workspace,cb)){
                    post(cb,"Resuming verified game code");
                    return root.resolve("android").toFile();
                }
                confirmDisposable(root.resolve("android"));
            }
            Path exe=directory(nativeDir).resolve("librexglue_cli.so");
            need(Files.isRegularFile(exe,NOFOLLOW_LINKS) && Files.isExecutable(exe),
                 "Android game translator is missing. Reinstall the APK.");
            Files.copy(inputs.resolve(MANIFEST),scratch.resolve(MANIFEST));
            translate(exe,scratch,cb);
            return adapt(scratch.resolve("generated/default").toFile(),kit,workspace,cb);
        }finally{
            clear(root,".translate");
        }
    }
}
