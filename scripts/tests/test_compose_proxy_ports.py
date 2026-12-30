"""Check where the stacks publish the proxy, with and without a bind address."""

import json
from pathlib import Path
import re
import secrets
import shutil
import subprocess
import unittest

from test_dev_stack import load_dev_stack

ROOT = Path(__file__).resolve().parents[2]

STACKS = {
    "core": ("build.docker-compose.yml",),
    "analyzer-harness": (
        "build.docker-compose.yml",
        "projects/analyzer-harness/docker-compose.base.yml",
        ".github/ci/ci.analyzer-harness.yml",
    ),
    "deployment": ("docker-compose.yml", "docker-compose.analyzers.yml"),
}

COMPOSE_FILES = ("*compose*.yml", ".github/ci/*.yml", "install/**/*compose*.yml", "projects/**/*compose*.yml")

NESTED_INTERPOLATION = re.compile(r"\$\{[A-Za-z_][A-Za-z0-9_]*:?[-+?][^}]*\$\{")


def render_proxy_ports(files, bind_address):
    launcher = load_dev_stack()
    environment = launcher.build_environment(launcher.make_context(ROOT))
    environment.update({name: secrets.token_urlsafe(24) for name in (
        "OE_DB_PASSWORD", "ADMIN_PASSWORD", "POSTGRES_PASSWORD")})
    environment.pop("OE_PROXY_BIND_ADDRESS", None)
    if bind_address is not None:
        environment["OE_PROXY_BIND_ADDRESS"] = bind_address
    command = ["docker", "compose"]
    for file in files:
        command += ["-f", file]
    command += ["config", "--no-env-resolution", "--format", "json"]
    result = subprocess.run(command, cwd=ROOT, env=environment, text=True,
                            capture_output=True, timeout=30)
    if result.returncode != 0:
        raise AssertionError(result.stderr)
    ports = json.loads(result.stdout)["services"]["proxy"]["ports"]
    return sorted((port.get("host_ip") or "every address", port["target"]) for port in ports)


@unittest.skipUnless(shutil.which("docker"), "Docker Compose is required for configuration rendering")
class ComposeProxyPortsTest(unittest.TestCase):
    def test_stacks_publish_the_proxy_on_the_bind_address_only(self):
        for stack, files in STACKS.items():
            with self.subTest(stack=stack):
                self.assertEqual([("127.0.0.1", 80), ("127.0.0.1", 443)],
                                 render_proxy_ports(files, "127.0.0.1"))

    def test_stacks_publish_the_proxy_on_every_address_without_a_bind_address(self):
        for stack, files in STACKS.items():
            for bind_address in (None, ""):
                with self.subTest(stack=stack, bind_address=bind_address):
                    self.assertEqual([("every address", 80), ("every address", 443)],
                                     render_proxy_ports(files, bind_address))


class ComposeInterpolationTest(unittest.TestCase):
    """The testing server's Compose (v2.12) rejects a variable nested in another's default."""

    def test_compose_files_nest_no_variable_inside_another(self):
        files = sorted({file for pattern in COMPOSE_FILES for file in ROOT.glob(pattern)})
        self.assertIn(ROOT / "docker-compose.yml", files)
        for file in files:
            for number, line in enumerate(file.read_text().splitlines(), start=1):
                with self.subTest(file=str(file.relative_to(ROOT)), line=number):
                    self.assertIsNone(NESTED_INTERPOLATION.search(line), line.strip())


if __name__ == "__main__":
    unittest.main()
