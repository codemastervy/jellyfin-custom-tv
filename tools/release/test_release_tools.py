import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(__file__))
from plugin_version import plugin_version  # noqa: E402
from update_manifest import read_build_yaml, update  # noqa: E402

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))


class PluginVersionTests(unittest.TestCase):
    def test_versions_always_increase(self):
        tags = ["v0.20.1-homemedia.1", "v0.20.1-homemedia.12", "v0.20.2-homemedia.1", "v0.21.0-homemedia.1", "v1.0.0-homemedia.1"]
        versions = [[int(x) for x in plugin_version(t).split(".")] for t in tags]
        self.assertEqual(versions, sorted(versions))
        self.assertEqual(plugin_version("v0.20.1-homemedia.3"), "1.2001.3.0")

    def test_rejects_other_tags(self):
        for bad in ["v0.20.1", "0.20.1-rc.1", "v0.20.1-homemedia.x", "release"]:
            with self.assertRaises(ValueError):
                plugin_version(bad)


class ManifestTests(unittest.TestCase):
    def test_reads_the_real_build_yaml(self):
        meta = read_build_yaml(os.path.join(ROOT, "server-plugin", "build.yaml"))
        self.assertEqual(meta["guid"], "4f8f0f3e-6b0a-4c2e-9a77-b5b1d2a0c7e1")
        self.assertEqual(meta["targetAbi"], "12.4.0.0")
        self.assertIn("Home Media TV Android TV app", meta["description"])
        self.assertIn("not affiliated", meta["overview"])

    def test_adds_newest_first_and_replaces_same_version(self):
        meta = {"guid": "g", "name": "N", "targetAbi": "12.4.0.0", "changelog": "c"}
        m = update([], meta, "1.2001.1.0", "aa", "https://x/1.zip", "t1")
        m = update(m, meta, "1.2001.2.0", "bb", "https://x/2.zip", "t2")
        m = update(m, meta, "1.2001.2.0", "cc", "https://x/2b.zip", "t3")
        self.assertEqual(len(m), 1)
        self.assertEqual([v["version"] for v in m[0]["versions"]], ["1.2001.2.0", "1.2001.1.0"])
        self.assertEqual(m[0]["versions"][0]["checksum"], "cc")
        self.assertEqual(m[0]["versions"][0]["targetAbi"], "12.4.0.0")

    def test_keeps_other_plugins(self):
        m = update([{"guid": "other", "versions": []}], {"guid": "g", "name": "N", "targetAbi": "1"}, "1.0.0.0", "a", "https://x", "t")
        self.assertEqual([p["guid"] for p in m], ["other", "g"])


if __name__ == "__main__":
    unittest.main()
