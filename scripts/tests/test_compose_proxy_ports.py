"""Check where the E2E stacks publish the proxy once CI names a bind address."""

import json
from pathlib import Path
import secrets
import shutil
import subprocess
import unittest

from test_dev_stack import load_dev_stack

ROOT = Path(__file__).resolve().parents[2]

E2E_STACKS = {
    "core": ("build.docker-compose.yml",),
    "analyzer-harness": (
        "build.docker-compose.yml",
        "projects/analyzer-harness/docker-compose.base.yml",
        ".github/ci/ci.analyzer-harness.yml",
    ),
}


@unittest.skipUnless(shutil.which("docker"), "Docker Compose is required for configuration rendering")
class ComposeProxyPortsTest(unittest.TestCase):
    def test_e2e_stacks_publish_the_proxy_on_the_bind_address_only(self):
        launcher = load_dev_stack()
        environment = launcher.build_environment(launcher.make_context(ROOT))
        environment.update({name: secrets.token_urlsafe(24) for name in (
            "OE_DB_PASSWORD", "ADMIN_PASSWORD", "POSTGRES_PASSWORD")})
        environment["OE_PROXY_BIND_ADDRESS"] = "127.0.0.1"

        for stack, files in E2E_STACKS.items():
            with self.subTest(stack=stack):
                command = ["docker", "compose"]
                for file in files:
                    command += ["-f", file]
                command += ["config", "--no-env-resolution", "--format", "json"]
                result = subprocess.run(command, cwd=ROOT, env=environment, text=True,
                                        capture_output=True, timeout=30)
                self.assertEqual(0, result.returncode, result.stderr)
                ports = json.loads(result.stdout)["services"]["proxy"]["ports"]
                published = sorted((port.get("host_ip", "every address"), port["target"]) for port in ports)
                self.assertEqual([("127.0.0.1", 80), ("127.0.0.1", 443)], published)


if __name__ == "__main__":
    unittest.main()
