package io.candy.fableport;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Adapted from the existing title installer's bounded GameContent.Layout walk. */
final class IsoIndex {
    static final long MB=1L<<20;
    static final long IMAGE_BYTES=8738846720L;
    static final long GAME_BYTES=5370196338L;
    static final int FILE_COUNT=1456,FOLDER_COUNT=6;
    static final String IMAGE_SHA="b4b39feeed07d709405ab26765e90ac7104689859ff2f1be136c28b2a7397eb7";
    static final String LAYOUT_SHA="47f621f2135a1dc1e024e18eb3829d8b46ae4d9d3dfaf32288bd4cbef93cf2a9";
    private static final int MAX_FILES=32768;
    private static final long MAX_BYTES=16L*1024*MB;
    static void require(boolean ok,String reason) throws IOException {
        if(!ok)throw new IOException(reason);
    }
    static void check() throws IOException {
        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Import interrupted.");
    }
    static final class Entry {
        final String path;
        final long start,size;
        String sha;
        Entry(String path,long start,long size) {
            this.path=path;this.start=start;this.size=size;
        }
    }
    private static boolean component(String name) {
        return !name.isEmpty() && name.length()<=200 && !name.endsWith(".") && !name.endsWith(" ")
                && name.matches("[a-zA-Z0-9_. $()'!+@-]+");
    }
    private static boolean wanted(String file) {
        return file.equals("default.xex") || file.startsWith("AshGame/") || file.startsWith("Engine/");
    }
    static final class Layout {
        final List<Entry> files=new ArrayList<>();
        final TreeMap<String,String> index=new TreeMap<>();
        final Map<String,Entry> byPath=new HashMap<>();
        final List<String> folders=new ArrayList<>();
        final Set<String> names=new HashSet<>();
        final Set<Long> dirs=new HashSet<>();
        long length,base,bytes,dirBytes;
        int visited;
        void scan(FileChannel c,String path,long pos,long size,int depth)throws Exception {
            check();
            if(size==0)return;
            require(depth<=24 && size>=14 && size<=8*MB && (dirBytes+=size)<=32*MB
                    && dirs.add(pos) && pos>=0 && pos<=length-size,"Invalid disc folder.");
            ByteBuffer dir=Disc.read(c,pos,(int)size);
            Deque<Integer> todo=new ArrayDeque<>();
            Set<Integer> seen=new HashSet<>();
            todo.push(0);
            while(!todo.isEmpty()){
                int at=todo.pop();
                require(at>=0 && at+14<=size && seen.add(at) && ++visited<=MAX_FILES,"Invalid disc directory.");
                int left=dir.getShort(at)&65535, right=dir.getShort(at+2)&65535;
                if(left!=0)todo.push(left*4);
                if(right!=0)todo.push(right*4);
                int n=dir.get(at+13)&255;
                require(n>0 && at+14+n<=size,"Invalid file name.");
                String name=new String(dir.array(),at+14,n,StandardCharsets.US_ASCII);
                boolean folder=(dir.get(at+12)&16)!=0;
                if(path.isEmpty()){
                    if(folder && name.equalsIgnoreCase("AshGame"))name="AshGame";
                    else if(folder && name.equalsIgnoreCase("Engine"))name="Engine";
                    else if(!folder && name.equalsIgnoreCase("default.xex"))name="default.xex";
                    else continue; // No system updates or dashboard files.
                }
                long offset=base+Disc.uint(dir,at+4)*2048, len=Disc.uint(dir,at+8);
                String key=path+name;
                require(component(name) && key.length()<=448 && names.add(key.toLowerCase(Locale.ROOT))
                        && offset<=length-len,"Unsupported or damaged game data.");
                index.put(key,(folder?"D ":"F ")+offset+" "+len+" "+key+"\n");
                if(folder){
                    folders.add(key);
                    scan(c,key+"/",offset,len,depth+1);
                }
                else{
                    require(wanted(key) && (bytes+=len)<=MAX_BYTES && bytes<=length,"Invalid game size.");
                    Entry e=new Entry(key,offset,len);
                    files.add(e);byPath.put(key,e);
                }
            }
        }
        Layout(FileChannel c)throws Exception{
            require(c.size()==IMAGE_BYTES,"Select the matching original ISO.");
            length=Disc.verify(c);
            for(long b:new long[]{0x2080000L,0,0xFD90000L,0xFB20,0x20600}){
                if(b+65536+2048>length)continue;
                ByteBuffer h=Disc.read(c,b+65536,2048);
                if(!Arrays.equals(Disc.MAGIC,Arrays.copyOf(h.array(),20)))continue;
                base=b;
                scan(c,"",base+Disc.uint(h,20)*2048,Disc.uint(h,24),0);
                break;
            }
            files.sort(Comparator.comparingLong(f->f.start));
            long end=0;
            boolean exe=false,ash=false;
            for(Entry f:files){
                if(f.size>0){
                    require(f.start>=end,"Overlapping game files.");
                    end=f.start+f.size;
                }
                if(f.path.equals("default.xex") && f.size==Disc.EXE_LEN)exe=true;
                if(f.path.startsWith("AshGame/"))ash=true;
            }
            // The supported retail disc has an Engine tree of empty directories.
            // Files are indexed separately from directories.
            require(exe && ash && folders.contains("Engine") && bytes>Disc.EXE_LEN,
                    "Incomplete USA / Europe game data.");
            require(files.size()==FILE_COUNT && folders.size()==FOLDER_COUNT && bytes==GAME_BYTES &&
                    layoutSha().equals(LAYOUT_SHA),"This disc layout differs from the installed build.");
        }
        String layoutSha() throws Exception {
            java.security.MessageDigest h=java.security.MessageDigest.getInstance("SHA-256");
            for(String line:index.values())h.update(line.getBytes(StandardCharsets.US_ASCII));
            return Disc.hex(h.digest());
        }
    }
    private IsoIndex(){}
}
