"""The pre-commit hook formats frontend files only with the locked Prettier."""
import json
import os
import pathlib
import shutil
import subprocess
import tempfile
import unittest

HOOK = pathlib.Path(__file__).resolve().parents[2] / ".githooks" / "pre-commit"
SOURCE = "frontend/src/App.jsx"


class PreCommitPrettierTest(unittest.TestCase):
    def setUp(self):
        self.repo = pathlib.Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.repo)
        self.bin = self.repo / "fake-bin"
        # The hook checks for Java 21 before it looks at any file.
        self.executable(self.bin / "java", 'echo "    java.specification.version = 21" >&2')
        self.executable(self.bin / "npx", 'for f; do :; done; echo "formatted by npx" > "$f"')
        self.write("frontend/package-lock.json",
                   json.dumps({"packages": {"node_modules/prettier": {"version": "3.8.3"}}}))
        self.write(SOURCE, "original\n")
        self.git("init", "-q")
        self.git("add", "frontend/package-lock.json", SOURCE)

    def write(self, name, text):
        path = self.repo / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text)

    def executable(self, path, body):
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text("#!/bin/bash\n" + body + "\n")
        path.chmod(0o755)

    def install_prettier(self, version):
        self.executable(self.repo / "frontend/node_modules/.bin/prettier",
                        f'[ "$1" = --version ] && echo {version} || echo "formatted by {version}" > "$2"')

    def git(self, *args):
        return subprocess.run(["git", *args], cwd=self.repo, check=True, capture_output=True, text=True).stdout

    def run_hook(self):
        env = {k: v for k, v in os.environ.items() if not k.startswith("GIT_")}
        env.update(PATH=f"{self.bin}{os.pathsep}{env['PATH']}")
        return subprocess.run(["bash", str(HOOK)], cwd=self.repo, env=env, capture_output=True, text=True)

    def assert_refused(self, installed):
        result = self.run_hook()
        self.assertEqual(1, result.returncode, result.stdout + result.stderr)
        self.assertIn(f"needs Prettier 3.8.3 to format frontend files (installed: {installed})", result.stdout)
        self.assertEqual("original\n", (self.repo / SOURCE).read_text())

    def test_refuses_when_prettier_is_not_installed(self):
        self.assert_refused("none")

    def test_refuses_another_prettier_version(self):
        self.install_prettier("3.10.3")
        self.assert_refused("3.10.3")

    def test_formats_and_restages_with_the_locked_version(self):
        self.install_prettier("3.8.3")
        result = self.run_hook()
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        self.assertEqual("formatted by 3.8.3\n", self.git("show", f":{SOURCE}"))


if __name__ == "__main__":
    unittest.main()
