package io.candy.fableport;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Host checks never load a module or execute the Android linker. */
public final class LinkFixture {
    private interface Check { void run() throws IOException; }
    private static void rejected(Check task) throws IOException {
        try { task.run(); } catch (IOException expected) { return; }
        throw new AssertionError("An invalid input was accepted");
    }
    public static void main(String[] args) throws IOException {
        String op = args[0];
        File work = new File(args[1]);
        if (op.equals("validate")) {
            MobileLink.validate(work);
        } else if (op.equals("reject")) {
            for (int i = 1; i < args.length; i++) {
                File damaged = new File(args[i]);
                rejected(() -> MobileLink.validate(damaged));
            }
        } else if (op.equals("prepare")) {
            File kit = new File(args[2]);
            File a = MobileLink.prepare(kit, work);
            File b = MobileLink.prepare(kit, work);
            if (!a.equals(b) || !a.isFile()) throw new AssertionError("Unstable local source");
        } else if (op.equals("wrong-adapter")) {
            rejected(() -> MobileLink.prepare(new File(args[2]), work));
        } else if (op.equals("args")) {
            File kit = new File(args[2]), nativeDir = new File(args[3]), output = new File(work, "liblollipop.so");
            File[] all = new File(work, "objects").listFiles((dir, name) -> name.endsWith(".o"));
            if (all == null) throw new AssertionError("Missing inputs");
            List<File> objects = new ArrayList<>(Arrays.asList(all));
            Collections.reverse(objects);
            List<String> argv = MobileLink.arguments(kit, work, nativeDir, objects, output);
            Collections.reverse(objects);
            if (!argv.equals(MobileLink.arguments(kit, work, nativeDir, objects, output))) {
                throw new AssertionError("Object discovery order changed the link");
            }
            rejected(() -> MobileLink.arguments(kit, work, nativeDir, objects, new File(kit, "outside.so")));
            objects.set(0, objects.get(1));
            rejected(() -> MobileLink.arguments(kit, work, nativeDir, objects, output));
            objects.remove(0);
            rejected(() -> MobileLink.arguments(kit, work, nativeDir, objects, output));
            Files.write(new File(work, "argv.txt").toPath(), argv);
        } else {
            throw new AssertionError("Unknown test");
        }
    }
}
