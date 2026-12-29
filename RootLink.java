package local.pyusb.transfer;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/** Only accessed on the single worker. No text from the clipboard enters a command line. */
final class RootLink implements AutoCloseable {
    private final Process child;
    private final OutputStream pipe;
    private final InputStream replies;
    private boolean connected;

    static RootLink open(String apkPath) throws IOException {
        if (!apkPath.startsWith("/") || apkPath.contains("'") || apkPath.indexOf('\n')>=0)
            throw new IOException("Недопустимый путь приложения.");
        String launch="export CLASSPATH='"+apkPath+"'; exec /system/bin/app_process /system/bin local.pyusb.transfer.RootKeyboard";
        Process p;
        try { p=new ProcessBuilder("su","-c",launch).start(); }
        catch (IOException e) { throw new IOException("Root не найден. Проверь Magisk на телефоне.",e); }
        return new RootLink(p);
    }

    RootLink(Process p) {
        child=p;
        pipe=p.getOutputStream();
        replies=new BufferedInputStream(p.getInputStream());
    }

    private String read(int timeout) throws IOException {
        long end=System.nanoTime()+timeout*1000000L;
        ByteArrayOutputStream data=new ByteArrayOutputStream();
        while (System.nanoTime()<end) {
            if (replies.available()==0) {
                if (!child.isAlive()) {
                    InputStream err=child.getErrorStream();
                    byte[] buf=new byte[Math.min(err.available(),480)];
                    int n=buf.length>0 ? err.read(buf) : 0;
                    String msg=n>0?new String(buf,0,n,StandardCharsets.UTF_8).trim():"";
                    throw new IOException("Сеанс root завершён. Проверь разрешение Magisk. "+msg);
                }
                try { Thread.sleep(2); }
                catch(InterruptedException e) { throw new IOException("Операция прервана."); }
                continue;
            }
            int c=replies.read();
            if (c<0) throw new IOException("Нет ответа от root.");
            if (c=='\n') {
                String s=new String(data.toByteArray(),StandardCharsets.UTF_8).trim();
                if (s.startsWith("ERROR ")) throw new IOException(s.substring(6));
                return s;
            }
            if (data.size()>4096) throw new IOException("Слишком длинный ответ USB.");
            data.write(c);
        }
        throw new IOException("Нет ответа. Проверь Magisk и подключение USB.");
    }
    void hello() throws IOException { expect(read(35000),"HELLO"); }
    private void expect(String reply,String expected) throws IOException {
        if (!expected.equals(reply)) throw new IOException("Неожиданный ответ USB. "+reply);
    }
    private String ask(String line, int timeout) throws IOException {
        pipe.write((line+"\n").getBytes(StandardCharsets.US_ASCII));
        pipe.flush();
        return read(timeout);
    }
    void check() throws IOException { expect(ask("CHECK",5000),"SUPPORTED"); }
    void connect() throws IOException {
        expect(ask("CONNECT",9000),"ATTACHED");
        connected=true;
    }
    boolean ready() throws IOException {
        String reply=ask("STATE",2000);
        if ("WAIT".equals(reply)) return false;
        expect(reply,"READY");
        return true;
    }
    static String encode(KeyText keys, int index, boolean idle) {
        if (keys.isEnter(index)) return idle && index+1<keys.length() ? "IDLE":"ENTER";
        int k=keys.keyCode(index);
        return (keys.modifiers(index)==0?"T":"S")+(k<10?"0":"")+k;
    }
    void type(KeyText keys, int index, boolean idle) throws IOException {
        expect(ask(encode(keys,index,idle),2000),"OK");
    }
    @Override public void close() throws IOException {
        try {
            if (connected) {
                if (!child.isAlive()) throw new IOException("Сеанс прерван без подтверждения отключения.");
                expect(ask("CLOSE",6000),"CLOSED");
            }
        } finally {
            connected=false;
            try { pipe.close(); } catch(IOException ignored) {}
            try {
                if (!child.waitFor(2500,TimeUnit.MILLISECONDS))
                    throw new IOException("Проверь, восстановился ли режим USB. При необходимости перезагрузи телефон.");
            } catch (InterruptedException ignored) {Thread.currentThread().interrupt();}
            finally {
                replies.close();
                child.getErrorStream().close();
            }
        }
    }
}
