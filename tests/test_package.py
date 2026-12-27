"""Minimal package trees exercise installer gates without running an installer."""
import hashlib
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch
import zipfile

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "src"))
import package


class PackageTests(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.src = Path(folder.name)
        self.app = self.src / "app"
        self.plugin = self.app / package.module
        self.jar = self.plugin / "lib/paper.jar"
        self.jar.parent.mkdir(parents=True)
        manifest = b"Manifest-Version: 1.0\nBundle-Activator: local.papermap.Activator\n"
        (self.src / "MANIFEST.MF").write_bytes(manifest)
        (self.plugin / "META-INF").mkdir()
        (self.plugin / "META-INF/MANIFEST.MF").write_bytes(manifest)
        (self.app / "PaperMap.exe").write_bytes(b"fixture")
        self.pdfbox = self.jar.with_name("pdfbox.jar")
        self.pdfbox.touch()
        self.help = self.app / "guide.mm"
        self.help.write_bytes(b"documentation")
        digest = package.digest(self.help)
        (self.src / "freeplane-1.13.5.sha256").write_text(digest+"  guide.mm\n")
        self.write_jar()

    def write_jar(self, exclude=None, extra=None):
        with zipfile.ZipFile(self.jar, "w") as archive:
            for name in ("Activator", "PaperPanel", "ReadingNotes", "Workspace"):
                if name != exclude:
                    archive.writestr("local/papermap/"+name+".class", b"\xca\xfe\xba\xbe")
            if extra:
                archive.writestr(extra, b"fixture")

    def validate(self):
        def expected(path):
            if path == self.pdfbox:
                return "28948291a7d6addb91a158292f2e9348d2143720e25a9c87c91bbdd4b088475f"
            return hashlib.sha256(path.read_bytes()).hexdigest()
        with patch.object(package, "digest", expected):
            return package.check_payload(self.app, self.src)

    def test_known_documentation(self):
        self.assertIn("guide.mm", self.validate())

    def test_missing_jar(self):
        self.jar.unlink()
        with self.assertRaisesRegex(ValueError, "paper.jar"):
            self.validate()

    def test_missing_entry_class(self):
        self.write_jar(exclude="Activator")
        with self.assertRaisesRegex(ValueError, "Activator"):
            self.validate()

    def test_extra_jar_member(self):
        self.write_jar(extra="private.pdf")
        with self.assertRaisesRegex(ValueError, "private.pdf"):
            self.validate()

    def test_dependency_change(self):
        self.help.write_bytes(b"changed")
        with self.assertRaisesRegex(ValueError, "Dependency mismatch"):
            self.validate()

    def test_unlisted_files(self):
        for name in ("demo.mm", "document.pdf", "auto.properties", "metadata.tsv"):
            with self.subTest(name=name):
                f = self.plugin / name
                f.touch()
                with self.assertRaisesRegex(ValueError, "Unexpected files"):
                    self.validate()
                f.unlink()


if __name__ == "__main__":
    unittest.main()
