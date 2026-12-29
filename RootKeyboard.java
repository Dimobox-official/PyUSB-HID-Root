package local.pyusb.transfer;

import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

/**
 * Short-lived Magisk child of the foreground activity. No listener or service.
 * A private pipe carries one allow-listed text key at a time, never shell text.
 */
public final class RootKeyboard {
    private static final byte[] UP = new byte[8];
    private static final int ENTER = 40, HOME = 74, SHIFT = 2;

    private static void send(FileDescriptor fd, byte[] report) throws Exception {
        long until = System.nanoTime() + 350000000L;
        while (true) {
            try {
                if (Os.write(fd, report, 0, report.length) != report.length)
                    throw new IOException("Неполная запись HID.");
                return;
            } catch (ErrnoException e) {
                if (e.errno != OsConstants.EAGAIN && e.errno != OsConstants.EINTR) throw e;
                if (System.nanoTime() >= until) throw new IOException("ПК не читает клавиатуру. Проверь кабель.");
                Thread.sleep(2);
            }
        }
    }

    private static void tap(FileDescriptor fd, int key, int modifier) throws Exception {
        byte[] report = new byte[8];
        report[0] = (byte) modifier;
        report[2] = (byte) key;
        send(fd, report);
        try { Thread.sleep(7); }
        finally { send(fd, UP); }
    }

    static boolean printable(int key) {
        return (key >= 4 && key <= 39) || (key >= 44 && key <= 56 && key != 50);
    }

    private static void typing(Gadget usb, Path node, BufferedReader in, PrintWriter out) throws Exception {
        FileDescriptor fd = Os.open(node.toString(), OsConstants.O_WRONLY | OsConstants.O_NONBLOCK
                    | OsConstants.O_CLOEXEC | OsConstants.O_NOFOLLOW, 0);
        try {
            if (!OsConstants.S_ISCHR(Os.fstat(fd).st_mode)) throw new IOException("Узел HID недоступен.");
            out.println("ATTACHED");
            String cmd;
            while ((cmd=in.readLine()) != null && !cmd.equals("CLOSE")) {
                if (cmd.equals("STATE")) {
                    out.println(usb.configured() ? "READY" : "WAIT");
                    continue;
                }
                if (!usb.configured()) throw new IOException("USB отключён. Ввод остановлен.");
                if (cmd.equals("ENTER") || cmd.equals("IDLE")) {
                    tap(fd, ENTER, 0);
                    if (cmd.equals("IDLE")) {
                        // Replace the editor's automatic indentation with the source indentation.
                        Thread.sleep(38);
                        if (!usb.configured()) throw new IOException("USB отключён. Ввод остановлен.");
                        tap(fd, HOME, SHIFT);
                    }
                } else {
                    if (cmd.length()!=3 || (cmd.charAt(0)!='S' && cmd.charAt(0)!='T'))
                        throw new IOException("Недопустимый формат ввода.");
                    int key = Integer.parseInt(cmd.substring(1));
                    if (!printable(key)) throw new IOException("Допустимы только текстовые клавиши.");
                    tap(fd,key,cmd.charAt(0)=='S'?SHIFT:0);
                }
                out.println("OK");
                if (out.checkError()) break;
            }
        } finally {
            try { send(fd, UP); } catch (Exception ignored) {}
            Os.close(fd);
        }
    }

    public static void main(String[] args) {
        PrintWriter out = new PrintWriter(new OutputStreamWriter(
            new FileOutputStream(FileDescriptor.out), StandardCharsets.UTF_8), true);
        BufferedReader in = new BufferedReader(new InputStreamReader(
            new FileInputStream(FileDescriptor.in), StandardCharsets.US_ASCII));
        try {
            if (Os.getuid()!=0) throw new IOException("Magisk не предоставил root.");
            out.println("HELLO");
            String request=in.readLine();
            if (!"CHECK".equals(request) && !"CONNECT".equals(request)) return;
            boolean check=request.equals("CHECK");
            try (Gadget usb=new Gadget(new Gadget.SystemFiles())) {
                usb.prepare(check);
                if (!check) typing(usb, usb.attach(), in, out);
            }
            out.println(check ? "SUPPORTED" : "CLOSED");
        } catch (Throwable failure) {
            String description=failure.getMessage();
            if (description==null) description=failure.getClass().getSimpleName();
            for (Throwable extra : failure.getSuppressed()) description+=". "+extra.getMessage();
            out.println("ERROR "+description.replace('\n',' ').replace('\r',' '));
        }
    }
}
