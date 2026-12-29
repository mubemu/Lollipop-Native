package io.candy.fableport;

import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import static java.nio.file.StandardCopyOption.*;

/** Small records exchanged between the launcher and the single game process. */
final class AtomicRecord {
    static void write(Path target,byte[] bytes)throws IOException{
        Path temp=Files.createTempFile(target.getParent(),"record-",".part");
        try{
            try(FileOutputStream out=new FileOutputStream(temp.toFile())){
                out.write(bytes);out.getFD().sync();
            }
            Files.move(temp,target,ATOMIC_MOVE,REPLACE_EXISTING);
        }finally{Files.deleteIfExists(temp);}
    }
    private AtomicRecord(){}
}
