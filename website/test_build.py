"""Tests use only temporary files and do not publish releases."""
import hashlib
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import struct
import unittest
from unittest.mock import patch
from xml.etree import ElementTree

import build


class SiteTest(unittest.TestCase):
    def setUp(self):
        tmp = TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.folder = Path(tmp.name)
        self.make_release("9.8.7", "9.8.7")

    def make_release(self, version, other, linux=True, windows=None):
        self.release = {"tag_name": "v" + version, "prerelease": False, "draft": False}
        self.prefix = build.REPO + f"/releases/download/v{version}/"
        names = [f"WanderDial-{other}.apk", f"WanderDial-Windows-x64-{windows or other}.zip",
                 f"WanderDial-Chrome-Edge-{other}.zip"]
        if linux:
            names.extend([f"WanderDial-{version}-x86_64.AppImage", f"WanderDial-{version}-amd64.deb"])
        assets = []
        sums = []
        for name in names:
            data = name.encode()
            (self.folder / name).write_bytes(data)
            digest = hashlib.sha256(data).hexdigest()
            sums.append(f"{digest}  {name}")
            assets.append(dict(name=name, size=len(data), state="uploaded",
                               digest="sha256:" + digest, browser_download_url=self.prefix + name))
        (self.folder / "SHA256SUMS.txt").write_text("\n".join(sums))
        assets.append(dict(name="SHA256SUMS.txt", state="uploaded"))
        self.release["assets"] = assets

    def test_release_updates_both_languages(self):
        manifest = self.folder / "release.json"
        manifest.write_text(json.dumps(self.release))
        with patch.object(build, "OUT", self.folder / "site"):
            build.main(manifest, self.folder)
            urls = [node.text for node in ElementTree.parse(build.OUT / "sitemap.xml").iter()
                    if node.tag.endswith("}loc")]
            self.assertEqual(urls, [build.BASE, build.BASE + "en/"])
            for path in ("", "en/"):
                page = (build.OUT / path / "index.html").read_text(encoding="utf-8")
                self.assertIn(f'rel="canonical" href="{build.BASE}{path}"', page)
                self.assertIn('href="#iphone"', page)
                guide = page.split('id="iphone"', 1)[1].split('</section>', 1)[0]
                self.assertIn('href="../play/"' if path else 'href="./play/"', guide)
                self.assertEqual(guide.count('<li>'), 4)
                for label in ('PWA', 'Safari', 'Add to Home Screen' if path else '添加到主屏幕',
                              'Open as Web App' if path else '作为网页 App 打开',
                              'Edit Actions' if path else '编辑操作'):
                    self.assertIn(label, guide)
                self.assertIn('https://support.apple.com/', guide)
                self.assertIn('"softwareVersion": "9.8.7"', page)
                schema = json.loads(page.split('<script type="application/ld+json">')[1].split('</script>')[0])
                self.assertEqual(schema["installUrl"], build.BASE + "play/")
                self.assertIn("Linux", schema["operatingSystem"])
                self.assertEqual(len(schema["downloadUrl"]), 5)
                self.assertIn('id="download-linux"', page)
                self.assertIn('chmod +x WanderDial-9.8.7-x86_64.AppImage', page)
                self.assertIn('sudo apt install ./WanderDial-9.8.7-amd64.deb', page)
                self.assertIn('href="#panel-pwa"', page)
                self.assertEqual(page.count('href="#panel-'), len(build.IMAGES))
                prefix = "../" if path else "./"
                for name, (width, height) in build.IMAGES.items():
                    image = f"assets/{name}{'-en' if path else ''}.png"
                    self.assertIn(f'href="#panel-{name}" id="show-{name}"', page)
                    self.assertIn(f'id="panel-{name}" aria-labelledby="show-{name}"', page)
                    self.assertIn(f'src="{prefix}{image}"', page)
                    self.assertIn(build.BASE + image, schema["screenshot"])
                    with (build.OUT / image).open("rb") as png:
                        self.assertEqual(struct.unpack(">II", png.read(24)[16:]), (width, height))
                self.assertEqual(set([schema["name"], *schema["alternateName"]]),
                                 {"世界之声", "WanderDial", "Wander Dial"})
                self.assertIn("Wander Dial", page.split("<body>")[1])
                for asset in self.release["assets"]:
                    self.assertEqual(page.count(f'href="{self.prefix}{asset["name"]}"'), 1)

    def test_first_linux_release_and_previous_release(self):
        self.make_release("0.1.12", "0.1.12", linux=False)
        self.assertEqual(len(build.downloads(self.release, self.folder)[1]), 3)
        self.make_release("0.1.13", "0.1.12")
        files = build.downloads(self.release, self.folder)[1]
        self.assertEqual([file[2] for file in files], ["APK", "ZIP", "ZIP", "AppImage", "DEB"])
        for asset in self.release["assets"][3:5]:
            with patch.dict(asset, state="new"), self.assertRaisesRegex(ValueError, "not uploaded"):
                build.downloads(self.release, self.folder)

    def test_014_requires_matching_android_windows_and_extension(self):
        self.make_release("0.1.14", "0.1.12", windows="0.1.14")
        with self.assertRaisesRegex(ValueError, "WanderDial-0.1.14.apk"):
            build.downloads(self.release, self.folder)
        self.make_release("0.1.14", "0.1.14")
        version, files, _ = build.downloads(self.release, self.folder)
        self.assertEqual(version, "0.1.14")
        self.assertEqual(len(files), 5)
        for asset in self.release["assets"][:3]:
            with self.subTest(asset=asset["name"]), patch.dict(asset, state="new"), \
                    self.assertRaisesRegex(ValueError, "not uploaded"):
                build.downloads(self.release, self.folder)
        with patch.object(build, "OUT", self.folder / "site"):
            for lang, path in (("zh", "index.html"), ("en", "en/index.html")):
                build.render(lang, *build.downloads(self.release, self.folder))
                page = (build.OUT / path).read_text(encoding="utf-8")
                self.assertNotIn("0.1.12", page)
                for url, _, _ in files:
                    self.assertIn(f'href="{url}"', page)

    def test_015_downloads_and_backup_announcement(self):
        self.make_release("0.1.15", "0.1.15")
        with patch.object(build, "OUT", self.folder / "site"):
            for lang, path, feature in (("zh", "index.html", "备份"), ("en", "en/index.html", "favorites")):
                build.render(lang, *build.downloads(self.release, self.folder))
                page = (build.OUT / path).read_text(encoding="utf-8")
                self.assertIn(feature, page)
                self.assertNotIn("0.1.14", page)
                for asset in self.release["assets"]:
                    self.assertIn(f'href="{self.prefix}{asset["name"]}"', page)

    def test_skip_previews_and_station_catalog(self):
        for changes in [dict(draft=True), dict(prerelease=True), dict(tag_name="catalog-v1")]:
            with self.subTest(changes=changes), self.assertRaises(ValueError):
                build.downloads({**self.release, **changes}, self.folder)

    def test_reject_incomplete_or_mismatched_files(self):
        apk = self.release["assets"][0]
        for changes in [dict(state="new"), dict(size=0), dict(digest="sha256:deadbeef"),
                        dict(browser_download_url="https://example.org/unexpected.apk")]:
            with patch.dict(apk, changes), self.subTest(changes=changes), self.assertRaises(ValueError):
                build.downloads(self.release, self.folder)
        (self.folder / apk["name"]).write_bytes(b"x" * apk["size"])
        with self.assertRaisesRegex(ValueError, "failed verification"):
            build.downloads(self.release, self.folder)
