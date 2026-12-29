package local.pyusb.transfer;

import java.nio.charset.StandardCharsets;

final class Transfer {
    static byte[] encode(String text) {
        String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
        if (normalized.trim().isEmpty()) throw new IllegalArgumentException("Сначала вставь код.");
        if (normalized.indexOf('\0') != -1) throw new IllegalArgumentException("В тексте есть нулевой символ.");
        byte[] bytes = normalized.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > 512 * 1024) throw new IllegalArgumentException("Максимальный размер файла — 512 КиБ.");
        return bytes;
    }

    static String name(long timestamp, byte[] bytes) {
        return "PyUSB_" + timestamp + "_" + bytes.length + ".py";
    }
}
