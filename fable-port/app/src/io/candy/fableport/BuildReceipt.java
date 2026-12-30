package io.candy.fableport;

import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.DirectoryStream;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import static io.candy.fableport.SessionFiles.*;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.*;
import static java.nio.file.StandardOpenOption.*;

/** Only an app-private receipt can opt into a locally compiled module. */
final class BuildReceipt {
    static final long MAX_BYTES=256L<<20;
    private static Path location(Path base,String volume)throws IOException{
        check(volume!=null && volume.matches("[A-Z0-9-]{1,36}"),"Check the microSD card.");
        return folder(base,"bootstrap").resolve("build-"+volume);
    }
    static Identity read(Path base,String volume,String recipe,Identity legacy)throws IOException{
        check(recipe!=null&&recipe.matches("[0-9a-f]{64}"),"Unknown compiler version.");
        return recorded(base,volume,recipe,legacy);
    }
    private static Identity recorded(Path base,String volume,String recipe,Identity legacy)throws IOException{
        Path file=location(base,volume);
        if(!regular(file)||Files.size(file)>512)return legacy;
        String[] parts=new String(Files.readAllBytes(file),StandardCharsets.US_ASCII).split("\n",-1);
        if(parts.length!=7||!"v1".equals(parts[0])||!volume.equals(parts[1])||
           !parts[2].matches("[0-9a-f]{64}")||(recipe!=null&&!recipe.equals(parts[2]))||
           !legacy.exe.equals(parts[3])||!parts[4].matches("[0-9a-f]{64}")||
           !parts[5].matches("[0-9]{1,9}")||!parts[6].isEmpty())return legacy;
        long length=Long.parseLong(parts[5]);
        if(length<64 || length>MAX_BYTES)return legacy;
        return new Identity(parts[4],length,legacy.exe,legacy.exeBytes,legacy.cache,true,legacy.layout);
    }
    static MessageDigest digest()throws IOException{
        try{return MessageDigest.getInstance("SHA-256");}
        catch(NoSuchAlgorithmException ex){throw new IOException("SHA-256 unavailable.",ex);}
    }
    static String hex(byte[] bytes){
        String digits="0123456789abcdef";
        StringBuilder b=new StringBuilder(64);
        for(byte v:bytes)b.append(digits.charAt((v&255)>>4)).append(digits.charAt(v&15));
        return b.toString();
    }
    static String hash(Path path)throws IOException{
        check(regular(path),"A build file is missing.");
        MessageDigest d=digest();
        try(InputStream stream=Files.newInputStream(path,READ,NOFOLLOW_LINKS)){
            byte[] buf=new byte[128*1024];
            for(int n;(n=stream.read(buf))!=-1;)d.update(buf,0,n);
        }
        return hex(d.digest());
    }
    /** A quick metadata check on existing installs. Fresh ISO imports also verify every byte. */
    static String layout(Path game)throws IOException{
        check(directory(game),MISSING);
        Map<String,Long> entries=new TreeMap<>();
        collect(game,"",0,entries);
        MessageDigest md=digest();
        for(Map.Entry<String,Long> item:entries.entrySet()){
            md.update((item.getValue()+" "+item.getKey()+"\n").getBytes(StandardCharsets.UTF_8));
        }
        return hex(md.digest());
    }
    private static void collect(Path dir,String prefix,int depth,Map<String,Long> entries)throws IOException{
        check(depth<=IsoIndex.FOLDER_COUNT,MISSING);
        try(DirectoryStream<Path> stream=Files.newDirectoryStream(dir)){
            for(Path child:stream){
                String name=child.getFileName().toString().toLowerCase(Locale.ROOT);
                BasicFileAttributes a=Files.readAttributes(child,BasicFileAttributes.class,NOFOLLOW_LINKS);
                if(a.isRegularFile()&&name.equals(".nomedia"))continue;
                check((a.isDirectory()||a.isRegularFile()) && name.indexOf('\n')<0 && name.indexOf('\r')<0 &&
                      entries.size()<IsoIndex.FILE_COUNT+IsoIndex.FOLDER_COUNT,MISSING);
                String key=prefix+name;
                check(entries.put(key,a.isDirectory()?-1L:a.size())==null,MISSING);
                if(a.isDirectory())collect(child,key+"/",depth+1,entries);
            }
        }catch(java.nio.file.DirectoryIteratorException problem){throw new IOException(MISSING,problem);}
    }
    static boolean installed(Path root,Identity ref){
        Path dir=root.resolve("game");
        try{
            if(!directory(root)||!directory(dir)||!directory(dir.resolve("AshGame"))||
                    !directory(dir.resolve("Engine"))||!ref.layout.equals(layout(dir)))return false;
            verify(dir.resolve(EXE),ref.exeBytes,ref.exe,false,null);
            return true;
        }catch(IOException|RuntimeException unavailable){return false;}
    }

    /** The caller has validated the application-built ELF. Keep the old pair until commit. */
    static Identity publish(Path base,Path root,String volume,String recipe,Identity legacy,Path output)throws IOException{
        check(recipe.matches("[0-9a-f]{64}")&&regular(output),"Build inputs changed. Try again.");
        long bytes=Files.size(output);
        check(bytes>=64&&bytes<=MAX_BYTES,"Unexpected size for the compiled game.");
        String sha=hash(output);
        Identity next=new Identity(sha,bytes,legacy.exe,legacy.exeBytes,legacy.cache,true,legacy.layout);
        Path record=location(base,volume);
        try(Lease ignored=new Lease(record.getParent())){
            check(installed(root,legacy),"Reinsert the game card and retry setup.");
            Identity previous=recorded(base,volume,null,legacy);
            Path dir=folder(root,"arm64"),target=next.module(root);
            boolean existing=Files.exists(target,NOFOLLOW_LINKS);
            if(existing)check(regular(target),"Cannot update this card's game file.");
            boolean usable=existing&&Files.size(target)==bytes&&sha.equals(hash(target));
            if(!usable){
                check(!existing||(previous.localBuild&&sha.equals(previous.title)),
                      "An unrelated file occupies the build location. No files were replaced.");
                check(dir.toFile().getUsableSpace()>=bytes+(16L<<20),"Free more space on the microSD card.");
                Path temp=Files.createTempFile(dir,"build-",".part");
                try{
                    try(FileChannel out=FileChannel.open(temp,WRITE,NOFOLLOW_LINKS)){
                        verify(output,bytes,sha,true,out);
                        out.force(true);
                    }
                    verify(temp,bytes,sha,true,null);
                    Files.move(temp,target,ATOMIC_MOVE,REPLACE_EXISTING);
                }finally{Files.deleteIfExists(temp);}
            }
            verify(target,bytes,sha,true,null);
            String body="v1\n"+volume+"\n"+recipe+"\n"+legacy.exe+"\n"+sha+"\n"+bytes+"\n";
            AtomicRecord.write(record,body.getBytes(StandardCharsets.US_ASCII));
            if(previous.localBuild&&!previous.title.equals(sha)){
                Path old=previous.module(root);
                try{
                    if(regular(old)&&Files.size(old)==previous.titleBytes&&previous.title.equals(hash(old)))Files.delete(old);
                }catch(IOException unused){ /* The current pair is already durable. */ }
            }
        }
        return next;
    }
    private BuildReceipt(){}
}
