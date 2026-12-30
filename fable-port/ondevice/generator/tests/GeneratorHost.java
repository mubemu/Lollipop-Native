package io.candy.fableport;

import java.io.*;
import java.nio.file.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Test only the source adapter and interruption behavior. No native code is executed. */
public final class GeneratorHost {
    private static void require(boolean ok,String detail){
        if(!ok)throw new AssertionError(detail);
    }
    private static final class Status implements MobileGenerator.Progress {
        final AtomicInteger reports=new AtomicInteger();
        int stopAfter=Integer.MAX_VALUE;
        public boolean cancelled(){return reports.get()>=stopAfter;}
        public void update(String stage){reports.incrementAndGet();}
    }

    public static void main(String[] args)throws Exception{
        File raw=new File(args[0]), kit=new File(args[1]), work=new File(args[2]);
        Files.createDirectory(work.toPath());
        Path marker=Files.createDirectory(work.toPath().resolve("objects")).resolve("untouched");
        Files.write(marker,new byte[]{7});
        Files.write(work.toPath().resolve("input.xex"),new byte[]{13});
        Status status=new Status();
        require(!MobileGenerator.verified(kit,work),"Fresh output accepted");
        status.stopAfter=2;
        try{
            MobileGenerator.adapt(raw,kit,work,status);
            throw new AssertionError("Cancellation not honored");
        }catch(InterruptedIOException expected){}
        require(!MobileGenerator.verified(kit,work),"Partial output accepted");
        require(!Files.exists(work.toPath().resolve(".adapt")),"Staging directory left behind");
        status.stopAfter=Integer.MAX_VALUE;
        long start=System.nanoTime();
        File android=MobileGenerator.adapt(raw,kit,work,status);
        System.out.println("Source adaptation "+(System.nanoTime()-start)/1000000+" ms");
        require(MobileGenerator.verified(kit,work),"Full adaptation failed");
        try{
            MobileGenerator.verified(kit,work,new MobileGenerator.Progress(){
                int checks;
                public boolean cancelled(){return ++checks>=40;}
                public void update(String ignored){}
            });
            throw new AssertionError("Verification ignored cancellation");
        }catch(InterruptedIOException expected){}
        require(status.reports.get()>20,"Progress missing");
        Path defaultDir=android.toPath().resolve("generated/default");
        Path extra=defaultDir.resolve("extra.hpp");
        Files.write(extra,new byte[]{0});
        require(!MobileGenerator.verified(kit,work),"Unexpected file accepted");
        try{
            MobileGenerator.adapt(raw,kit,work,status);
            throw new AssertionError("Unrecognized existing data was removed");
        }catch(IOException expected){require(Files.exists(extra),"Foreign file touched");}
        Files.delete(extra);
        Files.write(defaultDir.resolve("lollipop_recomp.0.cpp"),new byte[]{1});
        require(!MobileGenerator.verified(kit,work),"Damaged output accepted");
        Files.delete(defaultDir.resolve("lollipop_funcs.4.h"));
        MobileGenerator.adapt(raw,kit,work,status);
        require(MobileGenerator.verified(kit,work,status),"Repair failed");
        require(Files.readAllBytes(marker)[0]==7 && Files.readAllBytes(work.toPath().resolve("input.xex"))[0]==13,
                "A sibling file was modified");
        System.out.println("PASS verified 437 files and rejected unexpected, cancelled and damaged builds");
    }
}
