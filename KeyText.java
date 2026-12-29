package local.pyusb.transfer;

import java.io.ByteArrayOutputStream;
import java.util.Locale;

/** A prevalidated text sequence. The caller handles layout changes manually. */
final class KeyText {
    private static final int ENTER = 0x28;
    private static final int SPACE = 0x2c;
    // Text key codes are all <= 0x38. Keep the two high bits for metadata.
    private static final int SHIFT_FLAG = 0x80;
    private static final int RU_FLAG = 0x40;
    private static final byte[] US = layout(false);
    private static final byte[] RU = layout(true);

    private static byte[] layout(boolean russian) {
        byte[] table = new byte[russian ? '№' + 1 : 128];
        table[' '] = SPACE;
        table['\n'] = ENTER;
        // Keyboard/Keypad page. Each pair of rows follows physical US keys.
        String qwerty = "qwertyuiopasdfghjklzxcvbnm";
        String letters = russian ? "йцукенгшщзфывапролдячсмить" : qwerty;
        for (int i = 0; i < qwerty.length(); i++) {
            int key = 0x04 + qwerty.charAt(i) - 'a';
            char lower = letters.charAt(i);
            table[lower] = (byte)key;
            table[Character.toUpperCase(lower)] = (byte)(key | SHIFT_FLAG);
        }
        row(table, 0x1e, "1234567890", russian ? "!\"№;%:?*()" : "!@#$%^&*()");
        row(table, 0x2d, russian ? "-=хъ\\" : "-=[]\\", russian ? "_+ХЪ/" : "_+{}|");
        row(table, 0x33, russian ? "жэёбю." : ";'`,./", russian ? "ЖЭЁБЮ," : ":\"~<>?");
        return table;
    }

    private static void row(byte[] table, int first, String normal, String shifted) {
        for (int i = 0; i < normal.length(); i++) {
            table[normal.charAt(i)] = (byte)(first + i);
            table[shifted.charAt(i)] = (byte)((first + i) | SHIFT_FLAG);
        }
    }

    private final byte[] keys;
    private final boolean tabs;

    private KeyText(byte[] keys, boolean tabs) {
        this.keys = keys;
        this.tabs = tabs;
    }

    static KeyText prepare(String text, boolean russian) {
        return prepare(text, russian, false);
    }

    static KeyText prepareMixed(String text, boolean startRussian) {
        return prepare(text, startRussian, true);
    }

    private static KeyText prepare(String text, boolean russian, boolean mixed) {
        if (text == null || text.isEmpty()) throw new IllegalArgumentException("Сначала вставь текст.");
        byte[] layout = russian ? RU : US;
        ByteArrayOutputStream out = new ByteArrayOutputStream(text.length());
        int line = 1, col = 1;
        boolean tabs = false;
        for (int i = 0; i < text.length();) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            if (cp == '\r') {
                if (i < text.length() && text.charAt(i) == '\n') i++;
                cp = '\n';
            }
            if (cp == '\t') {
                tabs = true;
                int n = 4 - (col - 1) % 4;
                for (int j = 0; j < n; j++) out.write(SPACE | (russian ? RU_FLAG : 0));
                col += n;
                continue;
            }
            if (mixed && (cp >= layout.length || layout[cp] == 0)) {
                russian = !russian;
                layout = russian ? RU : US;
            }
            if (cp >= layout.length || layout[cp] == 0) {
                String label = String.format(Locale.ROOT, "U+%04X", cp);
                int type = Character.getType(cp);
                if (type != Character.CONTROL && type != Character.FORMAT &&
                        type != Character.SURROGATE && !Character.isSpaceChar(cp)) {
                    label = "«" + new String(Character.toChars(cp)) + "» (" + label + ")";
                }
                String where = mixed ? "В раскладках US и RU" : "В раскладке " + (russian ? "RU" : "US");
                throw new IllegalArgumentException("Строка " + line + ", столбец " + col
                        + ". " + where + " нет символа " + label + ".");
            }
            out.write(layout[cp] | (russian ? RU_FLAG : 0));
            if (cp == '\n') {
                line++;
                col = 1;
            } else {
                col++;
            }
        }
        return new KeyText(out.toByteArray(), tabs);
    }

    int length() { return keys.length; }
    int keyCode(int index) { return keys[index] & 0x3f; }
    boolean isRussian(int index) { return (keys[index] & RU_FLAG) != 0; }
    int modifiers(int index) { return (keys[index] & SHIFT_FLAG) == 0 ? 0 : 2; }
    boolean isEnter(int index) { return keyCode(index) == ENTER; }
    boolean hasTabs() { return tabs; }
}
