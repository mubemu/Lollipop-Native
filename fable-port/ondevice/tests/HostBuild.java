package io.candy.fableport;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Run production scheduling against fresh private generated files with host Clang/LLD 19. */
public final class HostBuild {
    public static void main(String[] args)throws Exception{
        Path home=Paths.get(args[0]).toAbsolutePath(),tool=Paths.get(args[1]),raw=Paths.get(args[2]);
        int jobs=Integer.parseInt(args[3]);
        Path work=Files.createDirectories(home.resolve("work"));
        MobileBuilder.Command run=host(tool);
        check(jobs,home,work,raw,run);
    }
    static MobileBuilder.Command host(Path tool){
        return (argv,wd,name,limit,stop)->{
            List<String> cmd=new ArrayList<>(argv);
            String sub=cmd.remove(1);
            if(!sub.equals("clang")&&!sub.equals("ld.lld"))throw new AssertionError(sub);
            cmd.set(0,tool.resolve(sub.equals("clang")?"clang-19.exe":"ld.lld.exe").toString());
            if(sub.equals("ld.lld")){
                Path response=wd.toPath().resolve("host-link.rsp");
                List<String> lines=new ArrayList<>();
                for(String v:cmd.subList(1,cmd.size()))lines.add("\""+v.replace('\\','/')+"\"");
                Files.write(response,lines);
                cmd=Arrays.asList(cmd.get(0),"@"+response.toString());
            }
            MobileBuilder.PROCESS.run(cmd,wd,name,limit,stop);
        };
    }
    static void check(int jobs,Path home,Path work,Path raw,MobileBuilder.Command run)throws Exception{
        MobileBuilder.Report listener=new MobileBuilder.Report(){
            public void step(String s,int n,int total){
                if(total==0||n%20==0||n==total||n==1)System.out.println(s+"  "+n+" / "+total);
            }
            public boolean cancelled(){return false;}
            public int workers(){return jobs;}
        };
        String recipe=Files.readString(home.resolve("recipe.txt")).trim();
        MobileBuilder builder=new MobileBuilder(work,home.resolve("bin"),recipe,
            n->Files.newInputStream(home.resolve("assets").resolve(n)),listener,run,
            (nativeDir,kit,workspace,input,cb)->MobileGenerator.adapt(raw.toFile(),kit,workspace,cb));
        File output=builder.build();
        System.out.println("Validated linked ARM64 bytes "+output.length()+" SHA256 "+BuildReceipt.hash(output.toPath()));
        System.out.println(builder.timings());
    }
}
