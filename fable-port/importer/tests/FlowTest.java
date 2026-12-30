package io.candy.fableport;

import java.io.InterruptedIOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import static java.nio.file.StandardOpenOption.READ;

public final class FlowTest {
    private static void check(boolean value){if(!value)throw new AssertionError();}
    private static IsoImport.Result run(Path root,ImportFlow flow)throws Exception {
        try(FileChannel iso=FileChannel.open(root.resolve("synthetic.bin"),READ)){
            return IsoImport.run(iso,root.resolve("sd"),root.resolve("private"),"ABCD-1234",flow);
        }
    }
    public static void main(String[] args)throws Exception {
        Path root=Path.of(args[0]),sd=Files.createDirectory(root.resolve("sd")),game=sd.resolve("game");
        Files.createDirectory(root.resolve("private"));
        check(ImportFlow.canStart(game));
        check(ImportFlow.canStart(Files.createDirectory(game)));
        Path other=Files.write(sd.resolve("other"),new byte[]{8});
        check(!ImportFlow.canStart(other));
        check(!ImportFlow.canStart(sd));

        // Full image sizes must not overflow 32-bit arithmetic. These are counters only.
        ImportFlow.Update half=new ImportFlow.Update(IsoImport.Phase.READ_IMAGE,
                4369423360L,8738846720L,728,1456);
        check(half.permille==500&&half.label.contains("50.0%"));
        check(half.label.contains("4369 / 8738 MB")&&half.label.contains("728 / 1456 files"));
        check(new ImportFlow.Update(IsoImport.Phase.COPY_ASSETS,5370196337L,5370196338L,1455,1456)
                .permille==999);
        check(new ImportFlow.Update(IsoImport.Phase.VERIFY_ASSETS,5370196338L,5370196338L,1456,1456)
                .permille==1000);

        ImportFlow[] flow=new ImportFlow[1];
        flow[0]=new ImportFlow(u->{
            if(u.label.startsWith("Preparing")&&u.permille>0&&u.permille<1000)
                check(flow[0].cancel());
        });
        try {run(root,flow[0]);throw new AssertionError();}
        catch(InterruptedIOException expected){check(flow[0].cancelled()&&ImportFlow.canStart(game));}
        check(!flow[0].proceed(IsoImport.Phase.PUBLISH,0,1,3,3));
        List<String> updates=new ArrayList<>();
        flow[0]=new ImportFlow(u->{
            updates.add(u.label);
            if(u.finishing)check(!flow[0].cancel());
        });
        IsoImport.Result result=run(root,flow[0]);
        check(result.outcome==IsoImport.Outcome.RESUMED);
        check(result.copiedBytes>0&&result.copiedBytes<result.gameBytes);
        check(!ImportFlow.canStart(game)&&!flow[0].cancelled());
        check(updates.get(0).startsWith("Checking the disc"));
        for(String label:new String[]{"Checking the ISO","Preparing game","Verifying game"})
            check(updates.stream().anyMatch(s->s.startsWith(label)&&s.contains("100.0%")));
        check(updates.get(updates.size()-1).startsWith("Finishing"));
        check(Files.readAllBytes(other)[0]==8);
        System.out.println("PASS empty/live checks, 64-bit progress, accepted pause, verified resume, late cancellation refused");
    }
}
