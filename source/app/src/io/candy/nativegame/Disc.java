package io.candy.nativegame;

import java.io.*;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

final class Disc {
    static final String DIGEST="a687f47d537b011600146c665e59f5d2b4d4243284799d84fee7da45cdd2df26";
    static final int EXE_LEN=20561920;
    static final byte[] MAGIC="MICROSOFT*XBOX*MEDIA".getBytes(StandardCharsets.US_ASCII);
    static long uint(ByteBuffer b,int i){ return Integer.toUnsignedLong(b.getInt(i)); }
    static ByteBuffer read(FileChannel c,long pos,int len) throws IOException {
        if(pos<0 || len<0 || pos+len>c.size())throw new IOException("Disc image is incomplete");
        ByteBuffer b=ByteBuffer.allocate(len).order(ByteOrder.LITTLE_ENDIAN);
        while (b.hasRemaining()) {
            int k=c.read(b,pos+b.position());
            if(k<=0)throw new IOException("Could not read the disc image");
        }
        b.flip(); return b;
    }
    static String hex(byte[] bytes){
        final String digits="0123456789abcdef";
        char[] text=new char[bytes.length*2];
        int i=0;
        for(byte v:bytes){
            text[i++]=digits.charAt((v&255)>>>4);
            text[i++]=digits.charAt(v&15);
        }
        return new String(text);
    }
    static long verify(FileChannel c) throws Exception {
        return verify(c,null);
    }
    // Only write to an uncommitted private build file. The caller may publish
    // it after the complete payload, identity, and directory checks pass.
    static long verify(FileChannel c,OutputStream out) throws Exception {
        long length=c.size();
        if(length<EXE_LEN) throw new IOException("Select the full Xbox 360 ISO");
        for(long base:new long[]{0x2080000L,0,0xFD90000L,0xFB20,0x20600}){
            if(base+65536+2048>length) continue;
            ByteBuffer h=read(c,base+65536,2048);
            if(!Arrays.equals(MAGIC,Arrays.copyOf(h.array(),20)))continue;
            long sector=uint(h,20), len=uint(h,24);
            if(len<14 || len>8*1024*1024)throw new IOException("Invalid disc directory");
            ByteBuffer d=read(c,base+sector*2048,(int)len);
            Deque<Integer> todo=new ArrayDeque<>(); todo.push(0);
            Set<Integer> seen=new HashSet<>();
            boolean ash=false,engine=false;long exe=-1;
            while(!todo.isEmpty()){
                int i=todo.pop();
                if(i<0 || i+14>len || !seen.add(i))throw new IOException("Invalid disc directory entry");
                int l=d.getShort(i)&65535, r=d.getShort(i+2)&65535;
                if(l!=0)todo.push(l*4);if(r!=0)todo.push(r*4);
                long p=base+uint(d,i+4)*2048, size=uint(d,i+8);
                int n=d.get(i+13)&255;
                if(n==0||i+14+n>len||p+size>length)throw new IOException("Disc image is incomplete");
                String s=new String(d.array(),i+14,n,StandardCharsets.US_ASCII);
                boolean dir=(d.get(i+12)&16)!=0;
                if(dir && s.equalsIgnoreCase("AshGame"))ash=true;
                if(dir && s.equalsIgnoreCase("Engine"))engine=true;
                if(!dir && s.equalsIgnoreCase("default.xex") && size==EXE_LEN)exe=p;
            }
            if(!ash||!engine||exe<0)throw new IOException("Use the USA / Europe Xbox 360 disc");
            MessageDigest sha=MessageDigest.getInstance("SHA-256");
            byte[] buf=new byte[524288];
            for(int i=0;i<EXE_LEN;i+=buf.length){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Disc check cancelled");
                int n=Math.min(buf.length,EXE_LEN-i);
                ByteBuffer dest=ByteBuffer.wrap(buf,0,n);
                while(dest.hasRemaining())if(c.read(dest,exe+i+dest.position())<=0)throw new EOFException("Incomplete executable");
                sha.update(buf,0,n);
                if(out!=null)out.write(buf,0,n);
            }
            if(!hex(sha.digest()).equals(DIGEST))throw new IOException("Unsupported game revision");
            return length;
        }
        throw new IOException("This file is not an Xbox 360 ISO");
    }
}
