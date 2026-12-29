package io.candy.nativegame;

import java.io.BufferedOutputStream;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/** Run the existing supported-disc import into a fresh, unpublished build file. */
public final class ReadDisc {
    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Expected exactly one local ISO");
        Path input = Path.of(args[0]);
        if (!Files.isRegularFile(input, LinkOption.NOFOLLOW_LINKS))
            throw new IllegalArgumentException("Expected a regular image");
        Path game = Files.createDirectory(Path.of("game"));
        try (FileChannel image = FileChannel.open(input, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS);
             OutputStream out = new BufferedOutputStream(Files.newOutputStream(game.resolve("default.xex"),
                 StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE), 524288)) {
            if (image.size() != 8738846720L || Disc.verify(image, out) != image.size())
                throw new IllegalArgumentException("Unsupported disc size");
        }
    }
}
