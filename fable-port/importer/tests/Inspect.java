package io.candy.fableport;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;

/** The only host entry for user material indexes the disc and checks the XEX. */
public final class Inspect {
    public static void main(String[] args)throws Exception{
        if(args.length!=1)throw new IllegalArgumentException("One read-only image required.");
        Path path=Paths.get(args[0]);
        BasicFileAttributes before=Files.readAttributes(path,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
        if(!before.isRegularFile()||before.size()!=IsoIndex.IMAGE_BYTES)throw new IllegalArgumentException("Unexpected image");
        try(FileChannel c=FileChannel.open(path,StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS)){
            IsoIndex.Layout index=new IsoIndex.Layout(c);
            System.out.println("Verified XEX and layout only. Files "+index.files.size()+" folders "+index.folders.size()
                +" game_bytes "+index.bytes+" index_sha256 "+index.layoutSha());
        }
        BasicFileAttributes after=Files.readAttributes(path,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
        if(before.size()!=after.size() || !before.lastModifiedTime().equals(after.lastModifiedTime()))
            throw new IllegalStateException("Image changed.");
    }
}
