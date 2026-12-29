package local.pyusb.transfer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;

/** A single temporary interface in the active Android USB configuration. */
final class Gadget implements AutoCloseable {
    private static final String NAME = "hid.pyusb";
    private static final byte[] DESCRIPTOR = {
        5,1, 9,6, (byte)0xa1,1, 5,7, 0x19,(byte)0xe0, 0x29,(byte)0xe7,
        0x15,0, 0x25,1, 0x75,1, (byte)0x95,8, (byte)0x81,2,
        (byte)0x95,1, 0x75,8, (byte)0x81,1,
        (byte)0x95,5, 0x75,1, 5,8, 0x19,1, 0x29,5, (byte)0x91,2,
        (byte)0x95,1, 0x75,3, (byte)0x91,1,
        5,7, 0x19,0, 0x29,0x65, 0x15,0, 0x25,0x65,
        0x75,8, (byte)0x95,6, (byte)0x81,0, (byte)0xc0
    };

    // The test double models configfs side effects. These paths are fixed in the app.
    static class SystemFiles {
        Path config() {
            Path root = Paths.get("/config/usb_gadget");
            return Files.isDirectory(root) ? root : Paths.get("/sys/kernel/config/usb_gadget");
        }
        Path dev() { return Paths.get("/dev"); }
        Path controller(String name) { return Paths.get("/sys/class/udc", name, "state"); }
        void mkdir(Path p) throws IOException { Files.createDirectory(p); }
        void remove(Path p) throws IOException { Files.delete(p); }
        void link(Path p, Path target) throws IOException { Files.createSymbolicLink(p, target); }
        boolean linked(Path p) { return Files.isSymbolicLink(p); }
        boolean belongsTo(Path p, Path target) throws IOException {
            return linked(p) && Files.isSameFile(p, target);
        }
        void write(Path p, byte[] bytes) throws IOException {
            Files.write(p, bytes, StandardOpenOption.WRITE);
        }
    }

    private final SystemFiles fs;
    private Path gadget, function, link, udc;
    private String original;
    private boolean created, linked, detached;

    Gadget(SystemFiles files) { fs = files; }

    private static List<Path> list(Path parent, String glob) throws IOException {
        List<Path> paths = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(parent, glob)) {
            for (Path path : stream) paths.add(path);
        }
        return paths;
    }
    private static String read(Path p) throws IOException {
        return new String(Files.readAllBytes(p), StandardCharsets.US_ASCII).trim();
    }
    private void set(Path p, String value) throws IOException {
        fs.write(p, (value + "\n").getBytes(StandardCharsets.US_ASCII));
    }
    private static void waitMs(int ms) throws IOException {
        try { Thread.sleep(ms); }
        catch (InterruptedException ex) { throw new IOException("Операция прервана."); }
    }
    private static boolean unbound(String s) { return s.isEmpty() || s.equals("none"); }

    void prepare(boolean checkOnly) throws IOException {
        Path base = fs.config();
        if (!Files.isDirectory(base))
            throw new IOException("Нет доступа к USB configfs. Проверь Magisk и поддержку ядра.");
        List<Path> devices = list(base, "*");
        if (devices.isEmpty()) throw new IOException("В configfs нет устройств USB.");
        for (Path g : devices) {
            if (!Files.isRegularFile(g.resolve("UDC"))) continue;
            String value = read(g.resolve("UDC"));
            if (unbound(value)) continue;
            if (gadget != null) throw new IOException("Активны несколько USB-контроллеров.");
            gadget = g;
            original = value;
        }
        if (gadget == null) {
            if (!checkOnly) throw new IOException("USB не активен. Подключи кабель и выбери MIDI в настройках USB телефона.");
            gadget = devices.get(0);
        }
        if (!list(fs.dev(),"hidg[0-9]*").isEmpty())
            throw new IOException("Уже подключён другой HID. Отключи его перед проверкой.");
        udc = gadget.resolve("UDC");
        function = gadget.resolve("functions").resolve(NAME);
        if (Files.exists(function)) throw new IOException("Интерфейс PyUSB уже занят. Закрой предыдущий сеанс или перезагрузи телефон.");
        if (!checkOnly) {
            if (!original.matches("[a-zA-Z0-9_.:-]+") || original.equals(".."))
                throw new IOException("Неизвестный контроллер USB.");
            List<Path> configs = list(gadget.resolve("configs"), "*");
            if (configs.size() != 1) throw new IOException("Нужна одна конфигурация USB. Выбери MIDI на телефоне.");
            link = configs.get(0).resolve("pyusb_kbd");
            if (Files.exists(link, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Имя PyUSB занято.");
        }
        try {
            fs.mkdir(function);
            created = true;
        } catch (IOException e) {
            throw new IOException("Ядро не разрешило создать HID. Возможны ограничения прошивки или отсутствие CONFIG_USB_CONFIGFS_F_HID. " + e.getMessage(), e);
        }
        set(function.resolve("subclass"), "1");
        set(function.resolve("protocol"), "1");
        set(function.resolve("report_length"), "8");
        fs.write(function.resolve("report_desc"), DESCRIPTOR);
    }

    Path attach() throws IOException {
        if (!created || link == null || !original.equals(read(udc)))
            throw new IOException("Режим USB изменился. Повтори подключение.");
        set(udc, "");
        detached = true;
        fs.link(link, function);
        linked = true;
        set(udc, original);
        detached = false;
        for (int i=0; i<100; i++) {
            List<Path> nodes = list(fs.dev(), "hidg[0-9]*");
            if (nodes.size() == 1 && !Files.isSymbolicLink(nodes.get(0))) return nodes.get(0);
            if (nodes.size() > 1) throw new IOException("Несколько HID-устройств. Ввод отменён.");
            waitMs(30);
        }
        throw new IOException("Узел клавиатуры не появился. Проверь режим USB и ядро.");
    }

    boolean configured() throws IOException {
        if (!linked || !fs.belongsTo(link, function) || !original.equals(read(udc))) return false;
        String state = read(fs.controller(original));
        return state.equals("configured");
    }

    @Override public void close() throws IOException {
        if (!created) return;
        IOException problem = null;
        try {
            if (linked && fs.linked(link)) {
                if (!fs.belongsTo(link, function))
                    throw new IOException("Ссылка USB была заменена. Чужой интерфейс оставлен без изменений.");
                String now = read(udc);
                if (original.equals(now)) {
                    set(udc, "");
                    detached = true;
                } else if (!unbound(now)) {
                    throw new IOException("Контроллер USB изменился.");
                }
                try { fs.remove(link); }
                catch (IOException first) {
                    waitMs(70);
                    if (fs.belongsTo(link, function)) fs.remove(link);
                    else if (fs.linked(link)) throw first;
                }
            }
        } catch (IOException e) { problem = e; }
        finally {
            if (detached) {
                try {
                    if (unbound(read(udc))) set(udc, original);
                    detached = false;
                } catch (IOException e) { if (problem==null) problem=e; else problem.addSuppressed(e); }
            }
            try {
                fs.remove(function);
                created = false;
            } catch (IOException e) { if (problem==null) problem=e; else problem.addSuppressed(e); }
        }
        if (problem != null)
            throw new IOException("Не удалось полностью вернуть USB. Переключи режим USB или перезагрузи телефон. " + problem.getMessage(), problem);
    }
}
