package local.pyusb.transfer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;

/** Java 8 standalone test. All paths, control writes and link operations are local fakes. */
public final class GadgetTest {
    private static final String ORIGINAL = "fake-controller";
    private static final List<String> ATTRS =
            Arrays.asList("subclass", "protocol", "report_length", "report_desc");

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static String read(Path path) throws IOException {
        return new String(Files.readAllBytes(path), StandardCharsets.US_ASCII).trim();
    }

    private static void put(Path path, String value) throws IOException {
        Files.write(path, (value + "\n").getBytes(StandardCharsets.US_ASCII));
    }

    private interface Action { void run() throws IOException; }

    private static void fails(Action action) {
        try {
            action.run();
            throw new AssertionError("Expected IOException");
        } catch (IOException expected) {
            check(expected.getSuppressed().length == 0, "Rollback also failed: " + expected);
        }
    }

    private static final class Fake extends Gadget.SystemFiles implements AutoCloseable {
        final Path root = Files.createTempDirectory("pyusb-fixture-");
        final Path base = root.resolve("gadgets"), device = base.resolve("g1");
        final Path cfg = device.resolve("configs/c.1"), udc = device.resolve("UDC");
        final Path functions = device.resolve("functions"), function = functions.resolve("hid.pyusb");
        final Path link = cfg.resolve("pyusb_kbd"), state = root.resolve("state");
        final Path node = root.resolve("dev/hidg0");
        final List<String> udcWrites = new ArrayList<>();
        String failure = "";
        int changes;

        Fake() throws IOException {
            Files.createDirectories(cfg);
            Files.createDirectories(functions);
            Files.createDirectory(dev());
            put(udc, ORIGINAL);
            put(state, "configured");
            put(cfg.resolve("existing"), "unchanged");
            put(functions.resolve("existing"), "unchanged");
        }

        @Override Path config() { return base; }
        @Override Path dev() { return root.resolve("dev"); }
        @Override Path controller(String name) {
            check(ORIGINAL.equals(name), "Unexpected controller");
            return state;
        }
        @Override void mkdir(Path path) throws IOException {
            check(path.equals(function), "Unexpected function");
            changes++;
            if (failure.equals("mkdir")) throw new IOException("Simulated mkdir failure");
            Files.createDirectory(path);
            for (String attr : ATTRS) Files.createFile(path.resolve(attr));
        }
        @Override boolean linked(Path path) {
            return link.equals(path) && Files.isRegularFile(link);
        }
        @Override boolean belongsTo(Path path, Path target) throws IOException {
            return linked(path) && read(path).equals(target.toString());
        }
        @Override void link(Path path, Path target) throws IOException {
            check(link.equals(path) && function.equals(target), "Wrong link");
            check(read(udc).isEmpty(), "Link while bound");
            changes++;
            if (failure.equals("link")) throw new IOException("Simulated link failure");
            Files.createFile(link);
            put(link, target.toString());
        }
        @Override void remove(Path path) throws IOException {
            changes++;
            if (link.equals(path)) {
                check(read(udc).isEmpty(), "Unlink while bound");
            } else {
                check(path.equals(function) && !linked(link), "Removing linked or foreign function");
                for (String attr : ATTRS) Files.delete(function.resolve(attr));
            }
            Files.delete(path);
        }
        @Override void write(Path path, byte[] bytes) throws IOException {
            changes++;
            if (!path.equals(udc)) {
                check(path.getParent().equals(function) && ATTRS.contains(path.getFileName().toString()),
                        "Unexpected write: " + path);
                if (failure.equals(path.getFileName().toString())) throw new IOException("Attribute error");
                Files.write(path, bytes, StandardOpenOption.TRUNCATE_EXISTING);
                return;
            }
            String value = new String(bytes, StandardCharsets.US_ASCII).trim();
            check(value.isEmpty() || value.equals(ORIGINAL), "Unexpected UDC name");
            udcWrites.add(value);
            if (value.isEmpty()) {
                if (failure.equals("detach")) throw new IOException("Simulated detach failure");
                Files.deleteIfExists(node);
            } else if (linked(link)) {
                if (failure.equals("bind")) throw new IOException("Simulated bind failure");
                Files.createFile(node);
            }
            put(udc, value);
        }
        void restored(String controller, String... writes) throws IOException {
            check(udcWrites.equals(Arrays.asList(writes)), "Wrong UDC writes: " + udcWrites);
            check(read(udc).equals(controller), "Controller changed");
            check(!Files.exists(link) && !Files.exists(function) && !Files.exists(node), "Leaked session");
            check(read(cfg.resolve("existing")).equals("unchanged"), "Existing config changed");
            check(read(functions.resolve("existing")).equals("unchanged"), "Existing function changed");
        }
        @Override public void close() throws IOException {
            Path[] entries;
            try (Stream<Path> paths = Files.walk(root)) {
                entries = paths.sorted(Comparator.reverseOrder()).toArray(Path[]::new);
            }
            for (Path path : entries) Files.delete(path);
        }
    }

    private static void probe(String controller) throws IOException {
        try (Fake fs = new Fake()) {
            put(fs.udc, controller);
            try (Gadget g = new Gadget(fs)) {
                g.prepare(true);
                check(Files.size(fs.function.resolve("report_desc")) > 0, "Missing descriptor");
                check(!fs.linked(fs.link) && fs.udcWrites.isEmpty(), "Probe attached");
                fails(g::attach);
            }
            fs.restored(controller);
        }
    }

    private static void session() throws IOException {
        try (Fake fs = new Fake()) {
            Gadget g = new Gadget(fs);
            try (Gadget session = g) {
                session.prepare(false);
                check(!session.configured(), "Unexpected active session");
                check(fs.node.equals(session.attach()), "Unexpected device");
                check(session.configured(), "Missing configured device");
                put(fs.state, "not attached");
                check(!session.configured(), "Disconnect not detected");
            }
            g.close();
            fs.restored(ORIGINAL, "", ORIGINAL, "", ORIGINAL);
        }
    }

    private static void rollback(String fault, String... writes) throws IOException {
        try (Fake fs = new Fake()) {
            fs.failure = fault;
            fails(() -> {
                try (Gadget g = new Gadget(fs)) {
                    g.prepare(false);
                    g.attach();
                }
            });
            fs.restored(ORIGINAL, writes);
        }
    }

    private interface Setup { void run(Fake fs) throws IOException; }

    private static void reject(Setup setup) throws IOException {
        try (Fake fs = new Fake()) {
            setup.run(fs);
            try (Gadget g = new Gadget(fs)) { fails(() -> g.prepare(false)); }
            check(fs.changes == 0, "Touched existing configuration");
        }
    }

    public static void main(String[] args) throws IOException {
        probe(ORIGINAL);
        probe("none");
        session();
        rollback("mkdir");
        rollback("report_desc");
        rollback("detach", "");
        rollback("link", "", ORIGINAL);
        rollback("bind", "", ORIGINAL, ORIGINAL);
        reject(fs -> put(fs.node, "other device"));
        reject(fs -> Files.createDirectory(fs.function));
        reject(fs -> put(fs.link, "already in use"));
        reject(fs -> Files.createDirectory(fs.device.resolve("configs/c.2")));
        reject(fs -> put(Files.createDirectory(fs.base.resolve("g2")).resolve("UDC"), "other"));
        reject(fs -> put(fs.udc, "none"));
        reject(fs -> put(fs.udc, "../other"));
        try (Fake fs = new Fake()) {
            try (Gadget g = new Gadget(fs)) {
                g.prepare(false);
                put(fs.udc, "another-controller");
                fails(g::attach);
            }
            fs.restored("another-controller");
        }
        System.out.println("PASS: simulated configfs probe, session, cleanup, rollback and conflict checks");
    }
}
