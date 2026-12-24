import io
import os
import stat
import sys
import unittest
import zipfile
from unittest.mock import patch

os.environ.setdefault("AWS_DEFAULT_REGION", "us-east-1")
with patch("boto3.client"), patch("boto3.resource"):
    import index


class PhotoBatchArchiveTests(unittest.TestCase):
    def make_zip(self, members):
        buffer = io.BytesIO()
        with zipfile.ZipFile(buffer, "w", compression=zipfile.ZIP_STORED) as archive:
            for name, data, mode in members:
                info = zipfile.ZipInfo(name)
                if mode is not None:
                    info.external_attr = mode << 16
                archive.writestr(info, data)
        buffer.seek(0)
        return zipfile.ZipFile(buffer, "r")

    def test_rejects_absolute_and_traversal_member_paths(self):
        for name in ("../escape.jpg", "/absolute.jpg", "C:\\temp\\photo.jpg"):
            with self.subTest(name=name), self.assertRaises(index.InvalidArchive):
                index._safe_member_name(name)

    def test_rejects_symlink_entries(self):
        archive = self.make_zip([
            ("link.jpg", b"x", stat.S_IFLNK | 0o777),
        ])
        with archive, self.assertRaisesRegex(index.InvalidArchive, "symlink_entry"):
            index._validate_archive(archive)

    def test_duplicate_and_unsupported_entries_are_reported(self):
        archive = self.make_zip([
            ("photos/one.jpg", b"first", None),
            ("photos/one.jpg", b"second", None),
            ("notes.txt", b"notes", None),
        ])
        with archive:
            entries, total = index._validate_archive(archive)
        self.assertEqual(16, total)
        self.assertEqual(".jpg", entries[0][3])
        self.assertEqual("duplicate_entry", entries[1][4])
        self.assertEqual("unsupported_file_type", entries[2][4])

    def test_accepts_valid_png_and_rejects_mismatched_signature(self):
        from PIL import Image

        valid = io.BytesIO()
        Image.new("RGB", (2, 2), "white").save(valid, format="PNG")
        index._validate_image(valid.getvalue(), ".png")
        with self.assertRaisesRegex(ValueError, "corrupt_image"):
            index._validate_image(b"\x89PNG\r\n\x1a\nnot-an-image", ".png")
        with self.assertRaisesRegex(ValueError, "image_signature_mismatch"):
            index._validate_image(b"\xff\xd8\xffnot-a-png", ".png")

    def test_photo_and_entry_ids_are_deterministic_per_zip_entry(self):
        batch_id = "79493c0c-a2d6-4f7c-8c47-dce9188105ea"
        first = index._entry_identity(batch_id, 3, "folder/image.jpg")
        retry = index._entry_identity(batch_id, 3, "folder/image.jpg")
        duplicate = index._entry_identity(batch_id, 4, "folder/image.jpg")
        self.assertEqual(first, retry)
        self.assertNotEqual(first, duplicate)


if __name__ == "__main__":
    unittest.main()
