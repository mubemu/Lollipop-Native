package io.candy.fableport;

import java.io.Closeable;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.UUID;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.*;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

/** Only fixed child names are read from the removable app directory. */
final class SessionFiles {
    static final String MODULE="liblollipop.so", EXE="default.xex";
    static final String BUSY="A game session is already running.";
    static final String WRONG="This card and this version do not match.";
    static final String MISSING="The game files on this microSD card are missing or incomplete.";
    static final String SIDECAR="Your game files are ready. Finish building the game on this device.";
    static final int BUFFER=256*1024;

    static final class Identity {
        final String title,exe,cache,layout;
        // Sorted, case-insensitive relative paths and sizes from the supported disc.
        static final String DISC_LAYOUT="d804814969e752254bcafcd95147472a61863a004d274a71d10d1257a94391af";
        final long titleBytes,exeBytes;
        final boolean localBuild;
        Identity(String title,long titleBytes,String exe,long exeBytes,String cache) {
            this(title,titleBytes,exe,exeBytes,cache,false,DISC_LAYOUT);
        }
        Identity(String title,long titleBytes,String exe,long exeBytes,String cache,boolean localBuild,String layout) {
            for(String hash:new String[]{title,exe,cache,layout})
                if(hash==null || !hash.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Invalid digest");
            if(titleBytes<64 || exeBytes<=0)throw new IllegalArgumentException("Invalid package identity");
            this.title=title; this.exe=exe; this.cache=cache;
            this.titleBytes=titleBytes; this.exeBytes=exeBytes;
            this.localBuild=localBuild;this.layout=layout;
        }
        Path module(Path root){
            return root.resolve("arm64").resolve(localBuild ? "local-"+title+".so" : MODULE);
        }
    }

    static final class Lease implements Closeable {
        private final FileChannel channel;
        private final FileLock lock;
        Lease(Path dir) throws IOException {
            channel=FileChannel.open(dir.resolve("session.lock"),CREATE,WRITE,NOFOLLOW_LINKS);
            try {
                lock=channel.tryLock();
                check(lock!=null,BUSY);
            } catch(OverlappingFileLockException e) {
                channel.close();throw new IOException(BUSY,e);
            } catch(IOException | RuntimeException e) {
                channel.close();throw e;
            }
        }
        @Override public void close() throws IOException {
            try {lock.release();} finally {channel.close();}
        }
    }

    static final class Session implements Closeable {
        final Lease lease;
        final Path module,game,user,cache;
        Session(Lease lease,Path module,Path game,Path user,Path cache) {
            this.lease=lease;this.module=module;this.game=game;this.user=user;this.cache=cache;
        }
        String[] arguments() {
            return new String[]{"--game_data_root="+game,"--user_data_root="+user,"--cache_root="+cache};
        }
        @Override public void close() throws IOException {lease.close();}
    }

    static void check(boolean ok,String message) throws IOException {
        if(!ok)throw new IOException(message);
    }
    static boolean directory(Path p){return Files.isDirectory(p,NOFOLLOW_LINKS);}
    static boolean regular(Path p){return Files.isRegularFile(p,NOFOLLOW_LINKS);}
    static Path folder(Path parent,String name) throws IOException {
        check(directory(parent),"Missing app storage.");
        Path out=parent.resolve(name);
        try {Files.createDirectory(out);} catch(FileAlreadyExistsException exists) { /* verify below */ }
        check(directory(out),"An app folder is inaccessible.");
        return out;
    }
    static Path card(Path externalFiles) throws IOException {
        Path dir=folder(externalFiles,"LollipopNative");
        folder(dir,"arm64");
        return dir;
    }

    // Only a previously validated resource version can be used. This is read as data
    // by the Vulkan backend. It is never loaded, linked or executed by Android.
    private static final long FRAME_BYTES=7521280L;
    private static final String FRAME_SHA="626b196d799606cd4250b7b29e04228692ab70cf56a5d1bbb56d748c8219f0eb";
    static Path privateFrameGen(Path directory) throws IOException {
        Path parent=directory.resolve("interpolation");
        if(!directory(parent))return null;
        Path out=parent.resolve("Lossless.dll");
        if(!regular(out))return null;
        verify(out,FRAME_BYTES,FRAME_SHA,false,null);
        return out;
    }
    static Path frameGen(Path directory, Path cardRoot) throws IOException {
        Path arm=cardRoot.resolve("arm64");
        Path incoming=arm.resolve("Lossless.dll");
        Path out=folder(directory,"interpolation").resolve("Lossless.dll");
        check(!Files.exists(out,NOFOLLOW_LINKS) || regular(out),WRONG);
        if(regular(out)){
            try {return privateFrameGen(directory);}
            catch(IOException damaged){
                if(!directory(arm) || !regular(incoming))throw damaged;
            }
        }
        if(!directory(arm) || !regular(incoming))return null;
        Path stage=out.resolveSibling("import-"+UUID.randomUUID()+".tmp");
        try {
            try(FileChannel ch=FileChannel.open(stage,CREATE_NEW,WRITE,NOFOLLOW_LINKS)){
                verify(incoming,FRAME_BYTES,FRAME_SHA,false,ch);
                ch.force(true);
            }
            verify(stage,FRAME_BYTES,FRAME_SHA,false,null);
            Files.move(stage,out,ATOMIC_MOVE,REPLACE_EXISTING);
        } finally {Files.deleteIfExists(stage);}
        return out;
    }
    private static String hex(byte[] digest) {
        String digits="0123456789abcdef";
        StringBuilder b=new StringBuilder(64);
        for(byte x:digest)b.append(digits.charAt((x&255)>>4)).append(digits.charAt(x&15));
        return b.toString();
    }
    static void verify(Path source,long expected,String hash,boolean elf,FileChannel out)
            throws IOException {
        check(regular(source) && Files.size(source)==expected,WRONG);
        MessageDigest md;
        try {md=MessageDigest.getInstance("SHA-256");}
        catch(NoSuchAlgorithmException e){throw new IOException("SHA-256 unavailable.",e);}
        byte[] header=new byte[64];
        long count=0;
        try(FileChannel ch=FileChannel.open(source,READ,NOFOLLOW_LINKS)){
            ByteBuffer buffer=ByteBuffer.allocate(BUFFER);
            while(true){
                buffer.clear();
                int got=ch.read(buffer);
                if(got<0)break;
                check(got>0 && count<=expected-got,WRONG);
                if(elf && count<header.length)
                    System.arraycopy(buffer.array(),0,header,(int)count,Math.min(got,header.length-(int)count));
                md.update(buffer.array(),0,got);
                count+=got;
                if(out!=null) {
                    buffer.flip();
                    while(buffer.hasRemaining())check(out.write(buffer)>0,"Private staging interrupted.");
                }
            }
        }
        check(count==expected && hash.equals(hex(md.digest())),WRONG);
        if(elf)check(header[0]==127 && header[1]=='E' && header[2]=='L' && header[3]=='F'
                && header[4]==2 && header[5]==1 && header[6]==1
                && header[16]==3 && header[17]==0 && (header[18]&255)==183 && header[19]==0,
                "Expected an Android ARM64 shared library.");
    }
    private static void content(Path root,Identity spec,boolean inventory) throws IOException {
        Path game=root.resolve("game");
        check(directory(root) && directory(game) && directory(game.resolve("AshGame")) &&
              directory(game.resolve("Engine")) && regular(game.resolve(EXE)),MISSING);
        if(inventory)check(spec.layout.equals(BuildReceipt.layout(game)),MISSING);
        check(directory(root.resolve("arm64")) && regular(spec.module(root)),SIDECAR);
        check(Files.size(game.resolve(EXE))==spec.exeBytes,WRONG);
        verify(game.resolve(EXE),spec.exeBytes,spec.exe,false,null);
    }
    private static void discardTemp(Path p) throws IOException {
        if(!regular(p))return;
        // Windows marks a read-only file as undeletable in host fixtures.
        if(java.io.File.separatorChar=='\\')p.toFile().setWritable(true);
        Files.delete(p);
    }
    private static void stage(Path source,Path destination,Identity spec) throws IOException {
        if(regular(destination) && !destination.toFile().canWrite() && Files.size(destination)==spec.titleBytes) {
            verify(source,spec.titleBytes,spec.title,true,null);
            boolean valid=true;
            try {verify(destination,spec.titleBytes,spec.title,true,null);}
            catch(IOException damaged) {valid=false;}
            if(valid)return;
        }
        check(!Files.exists(destination,NOFOLLOW_LINKS) || regular(destination),WRONG);
        Path tmp=destination.resolveSibling("incoming-"+UUID.randomUUID()+".tmp");
        try {
            try(FileChannel out=FileChannel.open(tmp,CREATE_NEW,WRITE,NOFOLLOW_LINKS)) {
                // Retain only this descriptor for writing. Never load a writable file.
                check(tmp.toFile().setReadOnly(),"Could not protect the private module.");
                verify(source,spec.titleBytes,spec.title,true,out);
                out.force(true);
            }
            check(!tmp.toFile().canWrite(),"Private module is writable.");
            verify(tmp,spec.titleBytes,spec.title,true,null);
            if(java.io.File.separatorChar=='\\' && regular(destination))destination.toFile().setWritable(true);
            Files.move(tmp,destination,ATOMIC_MOVE,REPLACE_EXISTING);
        } finally {discardTemp(tmp);}
    }

    // Only a fixed, verified, app-private driver may be selected. Never
    // interpret SD text or archive metadata as an executable path.
    static final String DRIVER_SO="libvulkan_freedreno.so";
    enum Driver {
        SYSTEM("system","",0,"",0,""),
        TURNIP_Z("turnipz050","TurnipZ-0.5.0.zip",2986440L,
            "fc60f2012aae6dfafcb6f122641f86e24224d347b37ec00962b81729a8cbeed7",14712552L,
            "c8cc73a2ab7258571efe90fc347e3c1928ad87141d00dd33175e1aef43795308"),
        THOR_360("mubemu360-1","",0,"",0,""),
        MESA_CONTROL("mesa2633","Mesa-Turnip-26.3.3-control.zip",2624757L,
            "c9dd457e2ad05577312bc9ba732290df4b81ab9c3344c3902117b395085b9a04",13923128L,
            "844521bf206ac8155561f3d37a36d423b2585ba5be48bb3641205147c14f8abe");
        final String id,name,archiveHash,driverHash;
        final long archiveBytes,driverBytes;
        Driver(String id,String name,long a,String ah,long d,String dh){
            this.id=id;this.name=name;archiveBytes=a;archiveHash=ah;driverBytes=d;driverHash=dh;
        }
        static Driver select(String key){
            if("thor360".equals(key)||"throughput3".equals(key)||"throughput".equals(key)
                    ||"depthtrial".equals(key))return THOR_360;
            for(Driver kind:values())if(kind.id.equals(key))return kind;
            return SYSTEM;
        }
    }

    interface DriverSource { java.io.InputStream open() throws IOException; }

    /** Pin the actual ARM64 ELF. A verified read-only copy never needs extraction again. */
    static void driver(Path files,Path root,Driver kind,DriverSource bundled,long bytes,String hash)
            throws IOException {
        if(kind==Driver.SYSTEM)return;
        if(kind!=Driver.THOR_360){
            bytes=kind.driverBytes;hash=kind.driverHash;
        }
        Path dir=folder(folder(files,"gpu_drivers"),kind.id),dest=dir.resolve(DRIVER_SO);
        if(regular(dest) && !dest.toFile().canWrite()){
            try {verify(dest,bytes,hash,true,null);return;}
            catch(IOException damaged){ /* Replace only from an authenticated source. */ }
        }
        check(!Files.exists(dest,NOFOLLOW_LINKS) || regular(dest),WRONG);
        Path temp=dir.resolve("incoming-"+UUID.randomUUID()+".tmp");
        try {
            if(kind==Driver.THOR_360){
                try(java.io.InputStream in=bundled.open()){writeDriver(in,temp,bytes);}
            }else{
                Path arm=root.resolve("arm64"),archive=arm.resolve(kind.name);
                check(directory(arm),WRONG);
                verify(archive,kind.archiveBytes,kind.archiveHash,false,null);
                try(java.util.zip.ZipFile zip=new java.util.zip.ZipFile(archive.toFile())){
                    java.util.zip.ZipEntry entry=zip.getEntry(DRIVER_SO);
                    check(zip.size()==2 && entry!=null && entry.getSize()==bytes,WRONG);
                    try(java.io.InputStream in=zip.getInputStream(entry)){writeDriver(in,temp,bytes);}
                }
            }
            check(!temp.toFile().canWrite(),WRONG);
            verify(temp,bytes,hash,true,null);
            Files.move(temp,dest,ATOMIC_MOVE,REPLACE_EXISTING);
        } finally {discardTemp(temp);}
    }
    private static void writeDriver(java.io.InputStream in,Path temp,long size) throws IOException {
        try(FileChannel out=FileChannel.open(temp,CREATE_NEW,WRITE,NOFOLLOW_LINKS)){
            check(temp.toFile().setReadOnly(),"Driver staging needs private storage.");
            byte[] block=new byte[BUFFER];
            long count=0;
            for(int n;(n=in.read(block))!=-1;){
                check(n>0 && count<=size-n,WRONG);
                ByteBuffer chunk=ByteBuffer.wrap(block,0,n);
                while(chunk.hasRemaining())check(out.write(chunk)>0,WRONG);
                count+=n;
            }
            check(count==size,WRONG);
            out.force(true);
        }
    }

    // The renderer scopes its driver-specific binaries under this shader schema.
    static Path graphicsCache(Path noBackup,String key) throws IOException {
        return folder(folder(noBackup,"graphics"),key);
    }

    private static String record(String token,String volume,Identity spec) throws IOException {
        check(token!=null && token.matches("[0-9a-f-]{36}") && volume!=null
                && volume.matches("[A-Z0-9-]{1,36}"),WRONG);
        return token+"\n"+volume+"\n"+spec.title+"\n"+spec.cache+"\n";
    }
    private static void prunePrior(Path modules,String active) throws IOException {
        // The directory is private to this tester. Leave unrelated names untouched.
        try(DirectoryStream<Path> dirs=Files.newDirectoryStream(modules)) {
            for(Path dir:dirs){
                String name=dir.getFileName().toString();
                if(name.equals(active)|| !name.matches("[0-9a-f]{64}") || !directory(dir))continue;
                Path lib=dir.resolve(MODULE);
                if(regular(lib))discardTemp(lib);
                try(DirectoryStream<Path> inside=Files.newDirectoryStream(dir)){
                    if(inside.iterator().hasNext())continue;
                }
                Files.delete(dir);
            }
        }
    }

    static String prepare(Path noBackup,Path root,String volume,Identity spec) throws IOException {
        Path base=folder(noBackup,"bootstrap");
        try(Lease ignored=new Lease(base)){
            Path ticket=base.resolve("ready");
            Files.deleteIfExists(ticket);
            content(root,spec,true);
            Path modules=folder(noBackup,"native");
            Path destination=folder(modules,spec.title).resolve(MODULE);
            stage(spec.module(root),destination,spec);
            prunePrior(modules,spec.title);
            String token=UUID.randomUUID().toString();
            Files.write(ticket,record(token,volume,spec).getBytes(StandardCharsets.US_ASCII),
                        CREATE_NEW,WRITE,NOFOLLOW_LINKS);
            return token;
        }
    }
    static Session claim(Path noBackup,Path temporary,Path root,String volume,String token,
                         Identity spec,boolean persistent) throws IOException {
        Path base=folder(noBackup,"bootstrap");
        Lease lease=new Lease(base);
        boolean held=false;
        try {
            Path ticket=base.resolve("ready");
            check(regular(ticket) && Files.size(ticket)<256 &&
                  record(token,volume,spec).equals(new String(Files.readAllBytes(ticket),StandardCharsets.US_ASCII)),
                  "Open the game from the launcher.");
            Files.delete(ticket);
            content(root,spec,false);
            Path modules=noBackup.resolve("native"),target=modules.resolve(spec.title),module=target.resolve(MODULE);
            check(directory(modules) && directory(target) && regular(module)
                  && Files.size(module)==spec.titleBytes && !module.toFile().canWrite(),WRONG);
            verify(module,spec.titleBytes,spec.title,true,null);
            Path cache=graphicsCache(noBackup,spec.cache);
            Path user=persistent ? folder(folder(noBackup,"saves"),"player1")
                : Files.createTempDirectory(folder(temporary,"sessions"),"run-");
            Session result=new Session(lease,module,root.resolve("game"),user,cache);
            held=true;
            return result;
        } finally {if(!held)lease.close();}
    }
    private SessionFiles(){}
}
