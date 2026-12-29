package local.pyusb.transfer;

import java.util.HashSet;
import java.util.Set;

/** Run with java local.pyusb.transfer.KeyTextTest. No framework required. */
public final class KeyTextTest {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static void equivalent(String input, boolean russian, String expectedUS) {
        KeyText keys = KeyText.prepare(input, russian);
        KeyText reference = KeyText.prepare(expectedUS, false);
        check(keys.length() == reference.length(), input);
        for (int i = 0; i < keys.length(); i++) {
            check(keys.isRussian(i) == russian, "Fixed layout at " + i);
            check(keys.keyCode(i) == reference.keyCode(i), "Code at " + i + " in " + input);
            check(keys.modifiers(i) == reference.modifiers(i), "Shift at " + i + " in " + input);
        }
    }

    private static void mixed(String input, boolean startRussian, boolean firstRussian, String... runs) {
        KeyText keys = KeyText.prepareMixed(input, startRussian);
        check(keys.hasTabs() == input.contains("\t"), "Tab flag for " + input);
        int i = 0;
        boolean ru = firstRussian;
        for (String run : runs) {
            KeyText expected = KeyText.prepare(run, ru);
            for (int j = 0; j < expected.length(); j++, i++) {
                check(keys.isRussian(i) == ru, "Layout at " + i + " in " + input);
                check(keys.keyCode(i) == expected.keyCode(j), "Code at " + i + " in " + input);
                check(keys.modifiers(i) == expected.modifiers(j), "Shift at " + i + " in " + input);
                check(keys.isEnter(i) == expected.isEnter(j), "Enter at " + i + " in " + input);
            }
            ru = !ru;
        }
        check(i == keys.length(), "Extra keys for " + input);
    }

    private static void reject(String input, boolean russian, String position, String code) {
        try {
            KeyText.prepare(input, russian);
            throw new AssertionError("Unexpectedly accepted " + code);
        } catch (IllegalArgumentException ex) {
            String s = ex.getMessage();
            check(s.contains(position) && s.contains(code), s);
        }
    }

    public static void main(String[] args) {
        Set<Integer> pairs = new HashSet<>();
        for (char c = 32; c <= 126; c++) {
            KeyText t = KeyText.prepare(String.valueOf(c), false);
            int k = t.keyCode(0), m = t.modifiers(0);
            check(t.length() == 1 && !t.hasTabs() && !t.isEnter(0), "Length for " + c);
            check((k >= 4 && k <= 39) || (k >= 44 && k <= 56 && k != 50), "Code for " + c);
            check((m == 0 || m == 2) && pairs.add(256 * m + k), "Modifier or duplicate for " + c);
        }
        KeyText sample = KeyText.prepare("aZ10:()_!\"\n ", false);
        int[] codes = {4,29,30,39,51,38,39,45,30,52,40,44};
        int[] mods = {0,2,0,0,2,2,2,2,2,2,0,0};
        for (int i = 0; i < codes.length; i++) {
            check(sample.keyCode(i) == codes[i] && sample.modifiers(i) == mods[i], "sample " + i);
            check(sample.isEnter(i) == (i == 10), "newline " + i);
        }
        equivalent("a\rb\r\n\nc\t\t \t", false, "a\nb\n\nc           ");
        equivalent("if x:\r\n\tpass\r\n\t\t", false, "if x:\n    pass\n        ");
        check(KeyText.prepare("\t", false).hasTabs(), "tab flag");
        equivalent("абвгдеёжзийклмнопрстуфхцчшщъыьэюя", true, "f,dult`;pbqrkvyjghcnea[wxio]sm'.z");
        equivalent("Щука, ЁЖ! №42: 5/7.", true, "Oerf? ~:! #42^ 5|7/");
        equivalent("!\"№;%:?*()_+\\/", true, "!@#$%^&*()_+\\|");
        for (int i = 0; i < 32; i++) {
            if (i != 9 && i != 10 && i != 13) reject("a" + (char)i, false, "столбец 2", "U+");
        }
        reject("\r\n\tж", false, "Строка 2, столбец 5", "U+0436");
        reject("Д\rШA", true, "Строка 2, столбец 2", "U+0041");
        reject("a\n🙂", false, "Строка 2, столбец 1", "U+1F642");
        reject("\u202e", true, "Строка 1, столбец 1", "U+202E");
        reject("\u007f", false, "Строка 1, столбец 1", "U+007F");
        reject("", false, "", "текст");
        mixed("print(\"Ёж!\")\r\n\tpass", false, false, "print(\"", "Ёж!\")\n    ", "pass");
        mixed("№\tAbя#?!", false, true, "№   ", "Ab", "я", "#?!");
        mixed("   4/7\r\nA, Б", true, true, "   4/7\n", "A, ", "Б");
        mixed("x!\t", true, false, "x!  ");
        mixed(" \n\t? 42", false, false, " \n    ? 42");
        try {
            KeyText.prepareMixed("xЯ\r\n\tЯ🎉", true);
            throw new AssertionError("Unexpected mixed layout success");
        } catch (IllegalArgumentException ex) {
            String s = ex.getMessage();
            check(s.contains("Строка 2, столбец 6") && s.contains("US и RU") && s.contains("U+1F389"), s);
        }
        System.out.println("PASS: fixed and mixed US / RU, CRLF, tabs, control rejection and diagnostics");
    }
}
