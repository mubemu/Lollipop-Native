package io.candy.fableport;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.*;
import static java.nio.file.StandardOpenOption.*;
import static io.candy.fableport.SessionFiles.*;

/** One retail save slot. The package name and local profile never come from the archive. */
final class SaveTransfer {
    static final String NAME="AshGame.sav", ZIP="Lollipop-Xendroid.zip";
    private static final String TITLE="565707D0", TYPE="00000001", PROFILE="B13EBABEBABEBABE";
    private static final String GAME=TYPE+"/"+NAME+"/"+NAME, META="Headers/"+TYPE+"/"+NAME+".header";
    private static final String INVALID="Choose a Lollipop Chainsaw AshGame.sav or a ZIP containing one save.";
    private static final String DAMAGED="The save ZIP is incomplete or unsupported. Try exporting it again.";
    private static final int SIZE=24768, HEAD=328, LIMIT=2*1024*1024;
    static final class Problem extends IOException {
        Problem(String message){super(message);}
    }
    private static void require(boolean ok,String problem)throws IOException{
        if(!ok)throw new Problem(problem);
    }
    private final byte[] payload, header;
    private final boolean hasMetadata;
    private SaveTransfer(byte[] data,byte[] metadata)throws IOException{
        require(data!=null && data.length==SIZE && ByteBuffer.wrap(data).getInt()==0x01330232,INVALID);
        payload=data;hasMetadata=metadata!=null;
        if(metadata==null){
            ByteBuffer b=ByteBuffer.allocate(HEAD);
            b.putInt(1).putInt(1).put("LOLLIPOP CHAINSAW".getBytes(StandardCharsets.UTF_16BE));
            b.position(264);b.put(NAME.getBytes(StandardCharsets.US_ASCII));
            b.putInt(320,0x565707D0);
            metadata=b.array();
        }
        ByteBuffer b=ByteBuffer.wrap(metadata);
        require(metadata.length==HEAD && b.getInt(4)==1 && b.getInt(320)==0x565707D0 &&
                (NAME+"\0").equals(new String(metadata,264,NAME.length()+1,StandardCharsets.US_ASCII)),
                "This header does not match the Lollipop Chainsaw save.");
        // The SDK resolves a zero owner against the active local profile. Keep the save verbatim.
        b.putLong(312,0L);
        header=metadata;
    }
    private static byte[] read(InputStream in,int limit)throws IOException{
        require(in!=null,"The selected file could not be opened.");
        byte[] buf=new byte[8192];
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        for(int n;(n=in.read(buf))!=-1;){
            require(n>0 && n<=limit-out.size(),"This file is too large. Choose one save or a single-title ZIP.");
            out.write(buf,0,n);
        }
        return out.toByteArray();
    }
    private static byte[] file(Path p,int limit)throws IOException{
        require(regular(p),"The save file is unavailable.");
        try(InputStream in=Files.newInputStream(p,READ,NOFOLLOW_LINKS)){return read(in,limit);}
    }
    static SaveTransfer open(InputStream in)throws IOException{
        byte[] bytes=read(in,LIMIT);
        if(bytes.length<4 || ByteBuffer.wrap(bytes).getInt()!=0x504b0304)return new SaveTransfer(bytes,null);
        try{return unzip(bytes);}
        catch(Problem e){throw e;}
        catch(IOException|IllegalArgumentException e){throw new Problem(DAMAGED);}
    }
    private static int u16(byte[] b,int i){return (b[i]&255)|((b[i+1]&255)<<8);}
    private static long u32(byte[] b,int i){return u16(b,i)|((long)u16(b,i+2)<<16);}
    private static SaveTransfer unzip(byte[] b)throws IOException{
        // Require a complete single-disk central directory as well as streamed entry CRCs.
        int end=b.length-22;
        for(;end>=Math.max(0,b.length-65557);end--)
            if(u32(b,end)==0x06054b50 && end+22+u16(b,end+20)==b.length)break;
        require(end>=0 && end>=b.length-65557 && u32(b,end+4)==0,DAMAGED);
        int count=u16(b,end+10);
        long offset=u32(b,end+16);
        require(count>0 && count<=128 && count==u16(b,end+8) && offset+u32(b,end+12)==end,DAMAGED);
        int cd=(int)offset, left=LIMIT;
        String root=null;
        byte[] data=null, meta=null;
        try(ZipInputStream zip=new ZipInputStream(new ByteArrayInputStream(b))){
            for(int i=0;i<count;i++){
                ZipEntry entry=zip.getNextEntry();
                require(entry!=null && cd+46<=end && u32(b,cd)==0x02014b50,DAMAGED);
                int nameLen=u16(b,cd+28), next=cd+46+nameLen+u16(b,cd+30)+u16(b,cd+32);
                require(next<=end && nameLen>0 && nameLen<=512 &&
                        entry.getName().equals(new String(b,cd+46,nameLen,StandardCharsets.UTF_8)),DAMAGED);
                String name=entry.getName().replace('\\','/').toLowerCase(Locale.ROOT);
                require(!name.startsWith("/") && !name.contains(":") && !name.contains("//") &&
                        !name.contains("\0") && !("/"+name+"/").contains("/../") &&
                        !("/"+name+"/").contains("/./"),DAMAGED);
                byte[] contents=read(zip,left);
                left-=contents.length;
                require(u32(b,cd+16)==entry.getCrc() && u32(b,cd+24)==contents.length &&
                        u32(b,cd+20)==entry.getCompressedSize(),DAMAGED);
                cd=next;
                if(entry.isDirectory())continue;
                boolean isMeta=name.endsWith("ashgame.sav.header");
                if(!isMeta && !name.endsWith("ashgame.sav"))continue;
                String canonical=(isMeta?META:GAME).toLowerCase(Locale.ROOT);
                String suffix=null;
                for(String option:new String[]{canonical,isMeta?"ashgame.sav.header":"00000001/ashgame.sav",isMeta?"ashgame.sav.header":"ashgame.sav/ashgame.sav",
                        isMeta?"ashgame.sav.header":"ashgame.sav"}){
                    if(name.equals(option) || name.endsWith("/"+option)){suffix=option;break;}
                }
                require(suffix!=null,INVALID);
                String base=name.substring(0,name.length()-suffix.length());
                for(String component:base.split("/")){
                    if(component.matches("[a-f0-9]{8}"))require(TITLE.equalsIgnoreCase(component),INVALID);
                }
                require(root==null || root.equals(base),"Choose one save and its matching header from one profile.");
                root=base;
                if(isMeta){require(meta==null,INVALID);meta=contents;}
                else{require(data==null,INVALID);data=contents;}
            }
            require(cd==end && zip.getNextEntry()==null,DAMAGED);
        }
        return new SaveTransfer(data,meta);
    }
    byte[] encode(boolean asZip)throws IOException{
        if(!asZip)return payload.clone();
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        try(ZipOutputStream z=new ZipOutputStream(out)){
            put(z,TITLE+"/"+GAME,payload);put(z,TITLE+"/"+META,header);
        }
        return out.toByteArray();
    }
    private static void put(ZipOutputStream z,String path,byte[] data)throws IOException{
        z.putNextEntry(new ZipEntry(path));z.write(data);z.closeEntry();
    }

    static SaveTransfer pair(InputStream raw,InputStream header)throws IOException{
        return new SaveTransfer(read(raw,SIZE),header==null?null:read(header,HEAD));
    }
    static SaveTransfer cardCopy(Path root)throws IOException{
        Path dir=root.resolve("saves"),input=dir.resolve("Xendroid.zip");
        require(directory(root) && directory(dir) && regular(input),
            "No card copy found. Use Import from file to choose AshGame.sav or a ZIP.");
        try(InputStream in=Files.newInputStream(input,READ,NOFOLLOW_LINKS)){return open(in);}
    }

    private static final class Slot {
        final Path raw,meta,staging;
        Slot(Path user)throws IOException{
            staging=user;
            Path title=folder(folder(user,PROFILE),TITLE);
            raw=folder(title,TYPE).resolve(NAME).resolve(NAME);
            meta=folder(folder(title,"Headers"),TYPE).resolve(NAME+".header");
        }
        boolean exists()throws IOException{
            Path parent=raw.getParent();
            if(Files.notExists(parent,NOFOLLOW_LINKS))return false;
            require(directory(parent),"The existing save slot is inaccessible.");
            if(Files.notExists(raw,NOFOLLOW_LINKS))return false;
            require(regular(raw),"The existing save cannot be read safely.");
            return true;
        }
        SaveTransfer load()throws IOException{
            require(exists(),"No local save yet. Choose Local profile and save in game, or import a save.");
            return new SaveTransfer(file(raw,SIZE),Files.notExists(meta,NOFOLLOW_LINKS)?null:file(meta,HEAD));
        }
        void install(SaveTransfer value)throws IOException{
            folder(raw.getParent().getParent(),NAME);
            // Only accept compatible slot headers. They contain no progress or payload offset.
            // Install the supplied package header first so the payload rename is the commit point.
            if(Files.notExists(meta,NOFOLLOW_LINKS))atomic(staging,meta,value.header);
            else{
                byte[] current=file(meta,HEAD);
                new SaveTransfer(value.payload,current.clone());
                long owner=ByteBuffer.wrap(current).getLong(312);
                require(owner==0 || owner==-1 || owner==Long.parseUnsignedLong(PROFILE,16),
                        "The existing local package belongs to another profile.");
                if(value.hasMetadata && !Arrays.equals(current,value.header))atomic(staging,meta,value.header);
            }
            // Commit only after all checks and backup writes. No partially written save is visible.
            atomic(staging,raw,value.payload);
        }
    }
    private static void atomic(Path base,Path target,byte[] data)throws IOException{
        require(Files.notExists(target,NOFOLLOW_LINKS) || regular(target),"The save destination is unavailable.");
        Path tmp=Files.createTempFile(base,"save-",".tmp");
        try{
            try(FileChannel stream=FileChannel.open(tmp,WRITE,NOFOLLOW_LINKS)){
                ByteBuffer b=ByteBuffer.wrap(data);
                while(b.hasRemaining())stream.write(b);
                stream.force(true);
            }
            require(Arrays.equals(file(tmp,data.length),data),"The save did not verify.");
            Files.move(tmp,target,ATOMIC_MOVE,REPLACE_EXISTING);
        }finally{Files.deleteIfExists(tmp);}
    }
    static byte[] export(Path privateRoot,boolean zip)throws IOException{
        try(Lease ignored=new Lease(folder(privateRoot,"bootstrap"))){
            Slot slot=new Slot(folder(folder(privateRoot,"saves"),"player1"));
            return slot.load().encode(zip);
        }
    }
    static SaveTransfer previous(Path privateRoot)throws IOException{
        try(Lease ignored=new Lease(folder(privateRoot,"bootstrap"))){
            Path previous=folder(folder(privateRoot,"saves"),"backups").resolve("previous.zip");
            require(regular(previous),"No backup yet. Replacing a local save creates one automatically.");
            return unzip(file(previous,LIMIT));
        }
    }
    static final class Details {
        final long modified;
        final boolean backup,pending;
        Details(long time,boolean backup,boolean pending){
            this.modified=time;this.backup=backup;this.pending=pending;
        }
    }
    private static final String JOURNAL="import.pending";
    static Details details(Path privateRoot)throws IOException{
        try(Lease ignored=new Lease(folder(privateRoot,"bootstrap"))){
            Path saves=folder(privateRoot,"saves");
            Slot slot=new Slot(folder(saves,"player1"));
            long modified=slot.exists()?Files.getLastModifiedTime(slot.raw,NOFOLLOW_LINKS).toMillis():0;
            Path journal=saves.resolve(JOURNAL);
            boolean pending=regular(journal);
            if(pending&&modified>0){
                // A shutdown between the final rename and journal removal is already committed.
                try{
                    SaveTransfer incoming=open(new ByteArrayInputStream(file(journal,LIMIT)));
                    if(incoming.sameAs(slot.load())){
                        Files.delete(journal);
                        pending=false;
                    }
                }catch(Problem unreadable){ /* Keep the choice to discard an invalid incoming file. */ }
            }
            return new Details(modified,regular(saves.resolve("backups/previous.zip")),pending);
        }
    }
    private boolean sameAs(SaveTransfer old){
        return Arrays.equals(old.payload,payload) && (!hasMetadata||Arrays.equals(old.header,header));
    }
    static SaveTransfer pending(Path privateRoot)throws IOException{
        try(Lease ignored=new Lease(folder(privateRoot,"bootstrap"))){
            return open(new ByteArrayInputStream(file(folder(privateRoot,"saves").resolve(JOURNAL),LIMIT)));
        }
    }
    static void discardPending(Path privateRoot)throws IOException{
        try(Lease ignored=new Lease(folder(privateRoot,"bootstrap"))){
            Files.deleteIfExists(folder(privateRoot,"saves").resolve(JOURNAL));
        }
    }
    boolean commit(Path privateRoot)throws IOException{
        try(Lease ignored=new Lease(folder(privateRoot,"bootstrap"))){
            Path saves=folder(privateRoot,"saves"),journal=saves.resolve(JOURNAL);
            Slot slot=new Slot(folder(saves,"player1"));
            SaveTransfer old=slot.exists()?slot.load():null;
            byte[] intent=encode(hasMetadata);
            if(Files.exists(journal,NOFOLLOW_LINKS)){
                SaveTransfer other=open(new ByteArrayInputStream(file(journal,LIMIT)));
                require(sameAs(other)&&other.sameAs(this)&&other.hasMetadata==hasMetadata,
                        "Finish or discard the interrupted import before starting another.");
            }
            if(old!=null && sameAs(old)){
                Files.deleteIfExists(journal);
                return false;
            }
            // Preserve the incoming data before rotating the backup, including during Restore.
            atomic(saves,journal,intent);
            if(old!=null){
                Path backups=folder(saves,"backups");
                byte[] backup=old.encode(true);
                require(Arrays.equals(unzip(backup).payload,old.payload),"The backup did not verify.");
                atomic(backups,backups.resolve("previous.zip"),backup);
            }
            slot.install(this);
            Files.deleteIfExists(journal);
            return old!=null;
        }
    }
}
