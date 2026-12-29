"""Exercise IDLE and Tcl text bindings inside a withdrawn editor. No OS input."""
import os
import tempfile
import unittest
from types import SimpleNamespace


class IdleIndentTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        # Isolate IDLE preferences and history before the first idlelib import.
        cls.profile = tempfile.TemporaryDirectory()
        cls.previous = {k: os.environ.get(k) for k in ("HOME", "USERPROFILE")}
        for key in cls.previous:
            os.environ[key] = cls.profile.name
        from idlelib import pyshell
        cls.root = pyshell.root = pyshell.Tk()
        cls.root.withdraw()
        pyshell.flist = pyshell.PyShellFileList(cls.root)
        cls.editor = pyshell.flist.new()
        cls.editor.top.withdraw()
        cls.editor.text.configure(exportselection=False)

    @classmethod
    def tearDownClass(cls):
        cls.editor.set_saved(True)
        cls.editor.close()
        cls.root.destroy()
        for key, old in cls.previous.items():
            if old is None:
                os.environ.pop(key, None)
            else:
                os.environ[key] = old
        cls.profile.cleanup()

    def type_text(self, source, compensate=True):
        text = self.editor.text
        text.delete("1.0", "end")
        text.mark_set("insert", "1.0")
        for i, char in enumerate(source):
            if char == "\n":
                self.editor.newline_and_indent_event(None)
                if compensate and i + 1 < len(source):
                    self.editor.home_callback(SimpleNamespace(state=1, keysym="Home"))
            else:
                # The default Tk text binding replaces a selection at the cursor.
                text.tk.call("::tk::TextInsert", text._w, char)
        return text.get("1.0", "end-1c")

    def test_roundtrip(self):
        for source in (
            "if True:\n    print(1)\nprint(2)",
            "for i in range(2):\n    if i:\n        print(i)\n    else:\n        pass\nprint(0)\n",
            "def f(x):\n    if x:\n        return x\n\n    return 0\n\n\nprint(f(1))",
            "numbers = (1,\n           2,\n           3)\nprint(numbers)",
            "if True:\n    print('Привет')\n\nprint('Готово')",
        ):
            with self.subTest(source=source):
                self.assertEqual(self.type_text(source), source)

    def test_default_autoindent_would_duplicate_spaces(self):
        source = "if True:\n    print(1)"
        self.assertEqual(self.type_text(source, compensate=False), "if True:\n        print(1)")

    def test_final_newline_inside_block_keeps_autoindent(self):
        source = "if True:\n    print(1)\n"
        self.assertEqual(self.type_text(source), source + "    ")


if __name__ == "__main__":
    unittest.main()
