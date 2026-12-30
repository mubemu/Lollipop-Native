package io.candy.fableport;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static io.candy.fableport.IsoIndex.*;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.*;

/** Offline import. Call from one worker thread with a read-only, seekable image.
 * The only publish operation renames a verified directory on the same card. */
public final class IsoImport {
    public enum Outcome { INSTALLED, RESUMED, VERIFIED_EXISTING }
    public enum Phase { INDEX, READ_IMAGE, COPY_ASSETS, VERIFY_ASSETS, PUBLISH }
    public interface Progress {
        /** Only reached for a supported disc layout. A compiler must check the input digest independently. */
        default void executable(FileChannel source,long offset,long bytes) throws IOException {}
        /** Return false to stop before publication. Each phase has a separate byte counter. */
        boolean proceed(Phase phase,long bytes,long total,int files,int count) throws IOException;
    }
    public static final class Result {
        public final Outcome outcome;
        public final long gameBytes,copiedBytes;
        public final int files;
        Result(Outcome status,long copied) {
            outcome=status;gameBytes=GAME_BYTES;copiedBytes=copied;files=FILE_COUNT;
        }
    }
    static final String EXISTING="Existing game data differs from this disc. Nothing was replaced.";
    static final String UNKNOWN="An unrecognized import folder is present. It was left untouched.";
    static final String BUSY="Another install or game session is active.";
    private static final String PARTIAL=".fable-import";
    private static final AtomicBoolean running=new AtomicBoolean();
    private static final int CHUNK=1024*1024;
    private final FileChannel source;
    private final Progress progress;
    private final Path root,privateRoot;
    private final String volume;
    private final byte[] buffer=new byte[CHUNK],comparison=new byte[CHUNK];
    private final MessageDigest image;
    private long position,copied,lastReport;
    private int done;

    private IsoImport(FileChannel c,Progress p,Path root,Path privateRoot,String volume) throws Exception {
        this.source=c;this.progress=p;this.root=root;this.privateRoot=privateRoot;this.volume=volume;
        image=MessageDigest.getInstance("SHA-256");
    }

    private static boolean exists(Path p){return Files.exists(p,NOFOLLOW_LINKS);}
    private static boolean folder(Path p){return Files.isDirectory(p,NOFOLLOW_LINKS);}
    private static boolean regular(Path p){return Files.isRegularFile(p,NOFOLLOW_LINKS);}
    private static boolean empty(Path p)throws IOException {
        require(folder(p),EXISTING);
        try(DirectoryStream<Path> entries=Files.newDirectoryStream(p)){
            return !entries.iterator().hasNext();
        }
    }
    private static void directory(Path p)throws IOException {
        if(!exists(p))Files.createDirectory(p);
        require(folder(p),UNKNOWN);
    }
    private static Path item(Path base,String name)throws IOException {
        Path p=base;
        for(String part:name.split("/",-1)){
            require(!part.isEmpty()&&!part.equals(".")&&!part.equals("..")&&part.indexOf('\\')<0,
                    "Invalid game path.");
            p=p.resolve(part);
            require(!Files.isSymbolicLink(p) && p.startsWith(base),UNKNOWN);
        }
        return p;
    }

    /** Same process lease location as SessionFiles. No SD directory is ever used for locking. */
    static Result run(FileChannel source,Path sd,Path noBackup,String volume,Progress progress) throws Exception {
        require(volume!=null&&volume.matches("[A-Z0-9-]{1,36}"),"Select the removable microSD.");
        require(sd.isAbsolute() && noBackup.isAbsolute() && folder(sd) && folder(noBackup) &&
                sd.equals(sd.normalize()) && noBackup.equals(noBackup.normalize()) &&
                !sd.startsWith(noBackup) && !noBackup.startsWith(sd),"Bad install roots.");
        if(!running.compareAndSet(false,true))throw new IOException(BUSY);
        try {
            Path trusted=noBackup.resolve("bootstrap");
            directory(trusted);
            try(FileChannel file=FileChannel.open(trusted.resolve("session.lock"),CREATE,WRITE,NOFOLLOW_LINKS);
                FileLock lock=file.tryLock()){
                require(lock!=null,BUSY);
                return new IsoImport(source,progress,sd,trusted,volume).install();
            } catch(OverlappingFileLockException busy){throw new IOException(BUSY,busy);}
        } finally {running.set(false);}
    }

    private void report(Phase phase,long at,long total,boolean force)throws IOException {
        check();
        if(!force && at-lastReport<8*MB)return;
        lastReport=at;
        if(progress!=null&&!progress.proceed(phase,at,total,done,FILE_COUNT))
            throw new InterruptedIOException("Import paused before publishing.");
    }

    private static long inventory(Path base,Layout layout,boolean complete)throws IOException {
        require(folder(base),EXISTING);
        Set<String> found=new HashSet<>();
        long[] bytes={0};
        Files.walkFileTree(base,new SimpleFileVisitor<Path>(){
            private String key(Path p)throws IOException{
                check();
                String k=base.relativize(p).toString().replace(java.io.File.separatorChar,'/');
                require(layout.index.containsKey(k) && found.add(k),EXISTING);
                return k;
            }
            @Override public FileVisitResult preVisitDirectory(Path p,BasicFileAttributes attrs)throws IOException{
                require(attrs.isDirectory()&&!attrs.isSymbolicLink(),EXISTING);
                if(!p.equals(base))require(layout.folders.contains(key(p)),EXISTING);
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFile(Path p,BasicFileAttributes attrs)throws IOException{
                Entry entry=layout.byPath.get(key(p));
                require(entry!=null && attrs.isRegularFile() && !attrs.isSymbolicLink()
                        && attrs.size()<=entry.size && (!complete || attrs.size()==entry.size),EXISTING);
                bytes[0]+=attrs.size();
                return FileVisitResult.CONTINUE;
            }
        });
        require(!complete || (found.size()==layout.index.size() && bytes[0]==GAME_BYTES),EXISTING);
        return bytes[0];
    }

    private Path candidate(boolean create)throws IOException {
        Path container=root.resolve(PARTIAL);
        Path claim=privateRoot.resolve("import-"+volume);
        String prefix=IMAGE_SHA+"\n";
        if(create&&!exists(claim)){
            require(!exists(container)||empty(container),UNKNOWN);
            String body=prefix+UUID.randomUUID()+"\n";
            Path pending=privateRoot.resolve("claim-"+UUID.randomUUID());
            Files.write(pending,body.getBytes(StandardCharsets.US_ASCII),CREATE_NEW,WRITE,NOFOLLOW_LINKS);
            Files.move(pending,claim,StandardCopyOption.ATOMIC_MOVE);
        }
        require(regular(claim)&&Files.size(claim)<256,UNKNOWN);
        String record=new String(Files.readAllBytes(claim),StandardCharsets.US_ASCII);
        require(record.length()==prefix.length()+37 && record.startsWith(prefix)&&record.endsWith("\n"),UNKNOWN);
        String token=record.substring(prefix.length(),record.length()-1);
        require(token.matches("[0-9a-f-]{36}"),UNKNOWN);
        if(create)directory(container);
        require(folder(container),UNKNOWN);
        Path work=container.resolve(token);
        try(DirectoryStream<Path> entries=Files.newDirectoryStream(container)){
            for(Path path:entries)require(path.equals(work)&&folder(path),UNKNOWN);
        }
        if(create)directory(work);
        require(folder(work),UNKNOWN);
        return work;
    }

    private static void read(FileChannel channel,byte[] dst,int n,long at)throws IOException {
        ByteBuffer b=ByteBuffer.wrap(dst,0,n);
        while(b.hasRemaining()){
            int got=channel.read(b,at+b.position());
            require(got>0,"Cannot read the complete file.");
        }
    }
    private int take(long n)throws IOException {
        int count=(int)Math.min(n,CHUNK);
        require(count>0 && position<=IMAGE_BYTES-count,"Image changed during import.");
        read(source,buffer,count,position);
        position+=count;
        image.update(buffer,0,count);
        report(Phase.READ_IMAGE,position,IMAGE_BYTES,false);
        return count;
    }
    private void skipTo(long offset)throws IOException {
        require(position<=offset && offset<=IMAGE_BYTES,"Unexpected file order.");
        while(position<offset)take(offset-position);
    }

    /** Establish the per-file digests under one complete image check before writing payloads. */
    private void authenticate(Layout layout)throws Exception {
        report(Phase.READ_IMAGE,0,IMAGE_BYTES,true);
        for(Entry e:layout.files){
            skipTo(e.start);
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            for(long left=e.size;left>0;){
                int n=take(left);
                digest.update(buffer,0,n);
                left-=n;
            }
            e.sha=Disc.hex(digest.digest());
            if(e.path.equals("default.xex"))require(Disc.DIGEST.equals(e.sha),"Executable changed.");
            done++;
        }
        skipTo(IMAGE_BYTES);
        require(source.size()==IMAGE_BYTES && Disc.hex(image.digest()).equals(IMAGE_SHA),
                "The complete image differs from this build. Nothing was published.");
        report(Phase.READ_IMAGE,position,IMAGE_BYTES,true);
    }

    /** Resume only inside the privately claimed area, after checking the entire prefix. */
    private void transfer(Entry e,Path target,long before)throws Exception {
        long prior=0;
        if(exists(target)){
            require(regular(target),EXISTING);
            prior=Files.size(target);
        }
        require(prior<=e.size,EXISTING);
        long count=0;
        if(prior<e.size){
            if(prior>0){
                try(FileChannel in=FileChannel.open(target,READ,NOFOLLOW_LINKS)){
                    while(count<prior){
                        int n=(int)Math.min(prior-count,CHUNK);
                        read(source,buffer,n,e.start+count);
                        read(in,comparison,n,count);
                        for(int k=0;k<n;k++)if(buffer[k]!=comparison[k])throw new IOException(EXISTING);
                        count+=n;
                        report(Phase.COPY_ASSETS,before+count,GAME_BYTES,false);
                    }
                }
            }
            try(FileChannel out=exists(target)?FileChannel.open(target,WRITE,NOFOLLOW_LINKS):
                                             FileChannel.open(target,WRITE,CREATE_NEW,NOFOLLOW_LINKS)){
                require(out.size()==count,EXISTING);
                out.position(count);
                while(count<e.size){
                    int n=(int)Math.min(e.size-count,CHUNK);
                    read(source,buffer,n,e.start+count);
                    ByteBuffer data=ByteBuffer.wrap(buffer,0,n);
                    while(data.hasRemaining())require(out.write(data)>0,"Cannot write to the card.");
                    count+=n;copied+=n;
                    report(Phase.COPY_ASSETS,before+count,GAME_BYTES,false);
                }
                out.force(false);
                require(out.size()==e.size,EXISTING);
            }
        }
        done++;
        report(Phase.COPY_ASSETS,before+e.size,GAME_BYTES,false);
    }

    private void verifyFiles(Path tree,Layout layout)throws Exception {
        done=0;
        report(Phase.VERIFY_ASSETS,0,GAME_BYTES,true);
        long checked=0;
        for(Entry asset:layout.files){
            Path file=item(tree,asset.path);
            require(regular(file)&&Files.size(file)==asset.size,EXISTING);
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            try(FileChannel in=FileChannel.open(file,READ,NOFOLLOW_LINKS)){
                for(long left=asset.size;left>0;){
                    int n=(int)Math.min(left,CHUNK);
                    read(in,buffer,n,asset.size-left);
                    digest.update(buffer,0,n);
                    checked+=n;left-=n;
                    report(Phase.VERIFY_ASSETS,checked,GAME_BYTES,false);
                }
            }
            require(Disc.hex(digest.digest()).equals(asset.sha),EXISTING);
            done++;
        }
        require(checked==GAME_BYTES && done==FILE_COUNT,EXISTING);
        report(Phase.VERIFY_ASSETS,checked,GAME_BYTES,true);
    }

    private Result install()throws Exception {
        report(Phase.INDEX,0,1,true);
        Layout layout=new Layout(source);
        report(Phase.INDEX,1,1,true);
        Path game=root.resolve("game");
        boolean existing=exists(game)&&!empty(game);
        Path tree=existing?game:candidate(true);
        long prior=inventory(tree,layout,existing);
        if(!existing){
            long remaining=GAME_BYTES-prior;
            long reserve=256*MB+layout.files.size()*262144L;
            require(remaining==0 || root.toFile().getUsableSpace()>=remaining+reserve,
                    "More free space is needed on this microSD card.");
        }
        Entry exe=layout.byPath.get("default.xex");
        if(progress!=null)progress.executable(source,exe.start,exe.size);
        authenticate(layout);
        if(!existing){
            require(tree.equals(candidate(false)) && (!exists(game)||empty(game)),EXISTING);
            for(String folder:layout.folders)directory(item(tree,folder));
            done=0;
            long at=0;
            report(Phase.COPY_ASSETS,0,GAME_BYTES,true);
            for(Entry e:layout.files){
                transfer(e,item(tree,e.path),at);
                at+=e.size;
            }
            report(Phase.COPY_ASSETS,at,GAME_BYTES,true);
        }
        verifyFiles(tree,layout);
        report(Phase.PUBLISH,0,1,true);
        inventory(tree,layout,true);
        if(existing)return new Result(Outcome.VERIFIED_EXISTING,0);
        require(folder(root) && tree.equals(candidate(false)),UNKNOWN);
        // An existing empty placeholder may be removed. Files.delete refuses a populated directory.
        if(exists(game)){
            require(empty(game),EXISTING);
            Files.delete(game);
        }
        // Same volume only. A non-atomic fallback could expose an incomplete installation.
        Files.move(tree,game,StandardCopyOption.ATOMIC_MOVE);
        return new Result(prior>0?Outcome.RESUMED:Outcome.INSTALLED,copied);
    }
}
