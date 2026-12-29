package local.pyusb.transfer;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/** Only memory streams are used. No root, device files, Android runtime or USB are needed. */
public class RootLinkTest {
    private static void ensure(boolean ok) {
        if(!ok) throw new AssertionError();
    }
    static class Peer extends Process {
        ByteArrayOutputStream writes=new ByteArrayOutputStream();
        ByteArrayInputStream replies;
        Peer(String reply) { replies=new ByteArrayInputStream(reply.getBytes(StandardCharsets.UTF_8)); }
        public InputStream getInputStream(){return replies;}
        public InputStream getErrorStream(){return new ByteArrayInputStream(new byte[0]);}
        public OutputStream getOutputStream(){return writes;}
        public int waitFor(){return 0;}
        public boolean waitFor(long t,TimeUnit unit){return true;}
        public int exitValue(){return 0;}
        public boolean isAlive(){return !messages().endsWith("CLOSE\n");}
        public void destroy(){throw new AssertionError("Unexpected kill");}
        String messages(){return new String(writes.toByteArray(),StandardCharsets.US_ASCII);}
    }
    public static void main(String[] args) throws Exception {
        Peer check=new Peer("HELLO\nSUPPORTED\n");
        try(RootLink r=new RootLink(check)){ r.hello(); r.check(); }
        ensure(check.messages().equals("CHECK\n"));
        Peer bad=new Peer("HELLO\nERROR Нет доступа к HID\n");
        try(RootLink r=new RootLink(bad)){
            r.hello();r.connect();throw new AssertionError();
        } catch(IOException expected) { ensure(expected.getMessage().contains("Нет доступа")); }
        ensure(bad.messages().equals("CONNECT\n"));
        Peer p=new Peer("HELLO\nATTACHED\nWAIT\nREADY\nOK\nOK\nOK\nOK\nOK\nCLOSED\n");
        KeyText keys=KeyText.prepareMixed("aA\nя\n",false);
        try(RootLink r=new RootLink(p)){
            r.hello();r.connect();
            ensure(!r.ready() && r.ready());
            for(int i=0;i<keys.length();i++) r.type(keys,i,true);
        }
        ensure(p.messages().equals("CONNECT\nSTATE\nSTATE\nT04\nS04\nIDLE\nT29\nENTER\nCLOSE\n"));
        StringBuilder all=new StringBuilder("АБВГДЕЁЖЗИЙКЛМНОПРСТУФХЦЧШЩЪЫЬЭЮЯ №");
        for(char c=32;c<127;c++)all.append(c);
        KeyText many=KeyText.prepareMixed(all.toString(),false);
        for(int i=0;i<many.length();i++) {
            String cmd=RootLink.encode(many,i,false);
            ensure(cmd.matches("[ST][0-9][0-9]"));
            ensure(RootKeyboard.printable(Integer.parseInt(cmd.substring(1))));
        }
        for(int n:new int[]{0,1,3,40,41,42,43,50,57,58,74,101,224,255}) ensure(!RootKeyboard.printable(n));
        System.out.println("PASS: probe, error, wait, layout, IDLE indentation, final Enter, allowlist and shutdown");
    }
}
