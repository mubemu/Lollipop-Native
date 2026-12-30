package io.candy.fableport;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import static io.candy.fableport.SessionFiles.*;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Unpack the three resources inside the signed app. No file from the card is a build tool. */
final class BuildKit {
    interface Assets { InputStream open(String name)throws IOException; }
    interface Stop { boolean cancelled(); }
    private static final String INVALID="Build tools are incomplete. Reinstall the official APK.";
    private static final Set<String> KITS=new HashSet<>(Arrays.asList("compiler","generator","link"));
    static void active(Stop stop)throws InterruptedIOException{
        if(stop.cancelled()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Setup paused.");
    }
    static void discard(Path parent,String name)throws IOException{
        check(directory(parent)&&(name.matches("[a-zA-Z0-9_-]{1,100}")||
              name.equals(".translate")||name.equals(".adapt")),"Invalid temporary folder.");
        Path child=parent.resolve(name);
        if(Files.notExists(child,NOFOLLOW_LINKS))return;
        check(directory(child),"Invalid temporary folder.");
        Files.walkFileTree(child,new SimpleFileVisitor<Path>(){
            @Override public FileVisitResult visitFile(Path f,BasicFileAttributes attr)throws IOException{
                Files.delete(f);return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult postVisitDirectory(Path d,IOException failure)throws IOException{
                if(failure!=null)throw failure;
                Files.delete(d);return FileVisitResult.CONTINUE;
            }
        });
    }
    static Path load(Path work,Path nativeDir,Assets assets,Stop stop)throws IOException{
        discard(work,"kit");
        Path kit=folder(work,"kit");
        Set<String> pending=new HashSet<>(KITS);
        for(int i=0;i<MobileProfile.FILES.length;i++){
            active(stop);
            String key=MobileProfile.FILES[i],hash=MobileProfile.HASHES[i];
            if(key.endsWith(".so")){
                check(key.matches("lib[a-zA-Z0-9_+.-]+\\.so"),INVALID);
                Path file=nativeDir.resolve(key);
                check(regular(file)&&Files.isExecutable(file)&&hash.equals(BuildReceipt.hash(file)),INVALID);
            }else{
                check(key.endsWith(".zip"),INVALID);
                String label=key.substring(0,key.length()-4);
                check(pending.remove(label),INVALID);
                try(InputStream input=assets.open("ondevice/"+key)){
                    unpack(input,folder(kit,label),hash,stop);
                }
            }
        }
        check(pending.isEmpty(),INVALID);
        return kit;
    }
    static void unpack(InputStream raw,Path dest,String expected,Stop stop)throws IOException{
        MessageDigest d=BuildReceipt.digest();
        long size=0;
        int entries=0;
        byte[] buffer=new byte[128*1024];
        try(DigestInputStream stream=new DigestInputStream(new BufferedInputStream(raw,buffer.length),d);
            ZipInputStream zip=new ZipInputStream(stream)){
            Set<String> seen=new HashSet<>();
            ZipEntry e;
            while((e=zip.getNextEntry())!=null){
                active(stop);
                String name=e.getName();
                check(!e.isDirectory()&&!name.startsWith("/")&&name.length()<512&&name.indexOf('\\')<0&&name.indexOf(':')<0
                     &&++entries<=12000&&seen.add(name),INVALID);
                Path target=dest.resolve(name);
                check(!target.equals(dest)&&target.startsWith(dest)&&target.equals(target.normalize()),INVALID);
                Files.createDirectories(target.getParent());
                try(OutputStream out=new BufferedOutputStream(Files.newOutputStream(target,StandardOpenOption.CREATE_NEW,
                        StandardOpenOption.WRITE,NOFOLLOW_LINKS))){
                    for(int n;(n=zip.read(buffer))!=-1;){
                        active(stop);size+=n;check(size<=(192L<<20),INVALID);out.write(buffer,0,n);
                    }
                }
                zip.closeEntry();
            }
            // ZipInputStream stops at the central directory. Hash the remaining bytes too.
            while(stream.read(buffer)!=-1)active(stop);
            check(entries>0&&expected.equals(BuildReceipt.hex(d.digest())),INVALID);
        }
    }
    private BuildKit(){}
}
