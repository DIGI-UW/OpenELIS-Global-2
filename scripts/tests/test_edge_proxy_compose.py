"""Regression checks for issue #3457: serving Vite dist/ from the edge proxy."""

import json
from pathlib import Path
import re
import secrets
import shutil
import subprocess
import unittest
import yaml

from test_dev_stack import load_dev_stack

ROOT = Path(__file__).resolve().parents[2]


class EdgeProxyConfigTest(unittest.TestCase):
    def test_production_and_installer_nginx_serve_dist_with_required_rules(self):
        for rel_path, expect_health in (
            ("volume/nginx/nginx-prod.conf", False),
            ("install/installerTemplate/linux/templates/nginx.conf", True),
        ):
            with self.subTest(config=rel_path):
                text = (ROOT / rel_path).read_text(encoding="utf-8")
                self.assertNotIn("frontend.openelis.org", text)
                self.assertIn("include /etc/nginx/mime.types;", text)
                self.assertIn("default_type application/octet-stream;", text)
                self.assertIn("gzip on;", text)
                self.assertIn("location /translation/ {", text)
                self.assertIn("try_files $uri =404;", text)
                self.assertIn('add_header Cache-Control "no-store" always;', text)
                self.assertIn("location = /index.html {", text)
                self.assertIn("location = /remoteEntry.js {", text)
                self.assertIn('add_header Cache-Control "no-cache" always;', text)
                self.assertIn("location /assets/ {", text)
                self.assertIn('add_header Cache-Control "public, max-age=31536000, immutable";', text)
                # Must omit `=404` so SPA routes internally redirect to `location = /index.html`.
                self.assertIn("try_files $uri $uri/ /index.html;", text)
                self.assertNotIn("try_files $uri $uri/ /index.html =404;", text)
                self.assertIn("location /api/ {", text)
                if expect_health:
                    self.assertIn("location = /health {", text)

    def test_installer_template_drops_separate_frontend_service(self):
        raw = (ROOT / "install/installerTemplate/linux/templates/docker-compose.yml").read_text(encoding="utf-8")
        # Render [% placeholder %] tokens before parsing so the template parses as YAML.
        rendered = re.sub(r"\[%[^%]+%\]", "placeholder", raw)
        compose = yaml.safe_load(rendered)
        services = compose["services"]
        self.assertIn("proxy.openelis.org", services)
        self.assertNotIn("frontend.openelis.org", services)
        setup_text = (ROOT / "install/installerTemplate/linux/setup_OpenELIS.py").read_text(encoding="utf-8")
        self.assertNotIn("ReactFrontend_DockerImage", setup_text)
        self.assertNotIn("DOCKER_FRONTEND_CONTAINER_NAME", setup_text)
        self.assertNotIn("frontend_name", setup_text)

    def test_publication_configs_omit_removed_frontend_service(self):
        workflow = yaml.safe_load((ROOT / ".github/workflows/publish-images.yml").read_text(encoding="utf-8"))
        matrix = workflow["jobs"]["publish-images"]["strategy"]["matrix"]["include"]
        services = {entry["compose_service"] for entry in matrix}
        self.assertIn("proxy", services)
        self.assertNotIn("frontend.openelis.org", services)

        manifest_step = (ROOT / ".github/workflows/publish-images.yml").read_text(encoding="utf-8")
        self.assertNotIn("'frontend.openelis.org'", manifest_step)
        self.assertNotIn('"frontend.openelis.org"', (ROOT / ".github/scripts/deploy-published-testing.py").read_text(encoding="utf-8"))
        self.assertNotIn('"frontend.openelis.org"', (ROOT / ".github/scripts/publish-release-manifest.cjs").read_text(encoding="utf-8"))

    def test_support_workflow_uses_root_context_and_scopes_proxy_builds(self):
        workflow = yaml.safe_load(
            (ROOT / ".github/workflows/publish-dev-support-images.yml").read_text(encoding="utf-8")
        )
        matrix = {entry["name"]: entry for entry in workflow["jobs"]["build-and-push"]["strategy"]["matrix"]["include"]}
        self.assertEqual(".", matrix["proxy"]["context"])
        self.assertEqual("./nginx-proxy/Dockerfile", matrix["proxy"]["file"])
        self.assertIn("changes", workflow["jobs"])
        self.assertIn("proxy", workflow["jobs"]["changes"]["outputs"])
        self.assertIn("support", workflow["jobs"]["changes"]["outputs"])


@unittest.skipUnless(shutil.which("docker"), "Docker Compose is required for configuration rendering")
class EdgeProxyComposeTest(unittest.TestCase):
    def test_ci_and_prod_stacks_drop_frontend_while_dev_keeps_vite(self):
        launcher = load_dev_stack()
        context = launcher.make_context(ROOT)
        env = launcher.build_environment(context)
        env.update({name: secrets.token_urlsafe(16) for name in ("OE_DB_PASSWORD", "ADMIN_PASSWORD", "POSTGRES_PASSWORD")})

        non_dev_stacks = {
            "build": ["docker", "compose", "-f", "build.docker-compose.yml"],
            "build-worktree": [
                "docker", "compose", "-f", "build.docker-compose.yml",
                "-f", ".github/ci/ci.memory-limits.yml",
                "-f", "build.docker-compose.worktree.yml",
            ],
            "analyzer-ci": [
                "docker", "compose", "-f", "build.docker-compose.yml",
                "-f", "projects/analyzer-harness/docker-compose.base.yml",
                "-f", ".github/ci/ci.analyzer-harness.yml",
                "-f", ".github/ci/ci.memory-limits.yml",
                "-f", ".github/ci/ci.memory-limits-harness.yml",
            ],
            "prod": ["docker", "compose", "-f", "docker-compose.yml"],
        }
        for name, cmd in non_dev_stacks.items():
            with self.subTest(stack=name):
                res = subprocess.run(cmd + ["config", "--no-env-resolution", "--format", "json"],
                                     cwd=ROOT, env=env, text=True, capture_output=True, timeout=30)
                self.assertEqual(0, res.returncode, res.stderr)
                services = json.loads(res.stdout)["services"]
                self.assertIn("proxy", services)
                self.assertNotIn("frontend.openelis.org", services)
                if name == "build":
                    proxy_build = services["proxy"]["build"]
                    self.assertEqual(str(ROOT), proxy_build["context"])
                    self.assertTrue(re.search(r"nginx-proxy/Dockerfile$", proxy_build["dockerfile"]))

        dev_cmd = launcher.compose_command(context, "config", "--no-env-resolution", "--format", "json")
        dev_res = subprocess.run(dev_cmd, cwd=ROOT, env=env, text=True, capture_output=True, timeout=30)
        self.assertEqual(0, dev_res.returncode, dev_res.stderr)
        dev_services = json.loads(dev_res.stdout)["services"]
        self.assertIn("frontend.openelis.org", dev_services)
        self.assertEqual("dev", dev_services["frontend.openelis.org"]["build"]["target"])
        self.assertTrue(dev_services["frontend.openelis.org"]["tty"])
        self.assertEqual("true", dev_services["frontend.openelis.org"]["environment"]["CHOKIDAR_USEPOLLING"])
        self.assertIn("frontend.openelis.org", dev_services["proxy"]["depends_on"])


if __name__ == "__main__":
    unittest.main()
