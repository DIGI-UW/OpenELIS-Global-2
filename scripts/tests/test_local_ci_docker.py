"""Run the Docker integration cases with OE_CI_DOCKER_TEST_IMAGE=alpine:3.21."""
import importlib.util
import io
import json
import os
from pathlib import Path
import shutil
import signal
import subprocess
import sys
import tempfile
import time
import unittest
from unittest.mock import patch
import uuid


REPO = Path(__file__).resolve().parents[2]
HELPER = REPO / "scripts/ci/owned_docker.py"
spec = importlib.util.spec_from_file_location("owned_docker", HELPER)
owned = importlib.util.module_from_spec(spec)
spec.loader.exec_module(owned)


class OwnershipTests(unittest.TestCase):
    def test_registers_buildable_tags_and_rejects_unowned_tags(self):
        with tempfile.TemporaryDirectory() as tmp:
            state = Path(tmp) / "openelis/local-ci/daemon" / ("oe2-ci-" + "a" * 32)
            state.mkdir(parents=True)
            services = {
                "web": {"build": {}, "image": state.name + "-web"},
                "external": {"image": "alpine:3.21"},
            }
            with patch.dict(os.environ, OE_CI_DOCKER_RUN=str(state), XDG_STATE_HOME=tmp), patch.object(
                sys, "argv", ["owned_docker.py", "compose", state.name + "-stack"]
            ), patch.object(sys, "stdin", io.StringIO(json.dumps({"services": services}))):
                owned.main()
            self.assertEqual(
                {p.name for p in state.iterdir()},
                {"image." + state.name + "-web:latest", "project." + state.name + "-stack"},
            )
            with self.assertRaises(ValueError):
                owned.remember(state, "image", "unrelated:dev")

    def test_daemon_failure_preserves_ownership_for_retry(self):
        with tempfile.TemporaryDirectory() as tmp:
            state = Path(tmp) / "oe2-ci-test"
            state.mkdir()
            owned.remember(state, "image", "oe2-ci-test-image")
            failure = subprocess.CalledProcessError(1, "docker")
            with patch.object(owned, "docker", side_effect=failure):
                with self.assertRaises(subprocess.CalledProcessError):
                    owned.cleanup(state)
            self.assertTrue(state.is_dir())
            with patch.object(owned, "docker", return_value=[]):
                owned.cleanup(state)
            self.assertFalse(state.exists())


@unittest.skipUnless(os.getenv("OE_CI_DOCKER_TEST_IMAGE"), "requires an explicitly selected local Docker image")
class LocalDockerTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.env = dict(os.environ, XDG_STATE_HOME=str(self.root / "state"))
        self.base = self.env["OE_CI_DOCKER_TEST_IMAGE"]
        self.docker("image", "inspect", self.base)

    def docker(self, *args):
        return subprocess.check_output(["docker", *args], text=True)

    def tool(self, *args):
        return [sys.executable, str(HELPER), *args]

    def test_public_frontend_only_and_failed_build(self):
        repo = self.root / "repo"
        (repo / "frontend").mkdir(parents=True)
        (repo / "scripts/ci").mkdir(parents=True)
        for name in ["run-ci-checks.sh", "ci/owned_docker.py", "ci/frontend.sh"]:
            shutil.copy2(REPO / "scripts" / name, repo / "scripts" / name)
        def git(*args):
            subprocess.run(["git", "-C", str(repo), *args], check=True, capture_output=True)
        git("init", "-q")
        for case, recipe, success in [
            ("success", "", True),
            ("failure", "RUN false\n", False),
        ]:
            (repo / "frontend/Dockerfile").write_text(f"FROM {self.base}\n{recipe}")
            git("add", ".")
            git("-c", "user.name=Test", "-c", "user.email=test@example.invalid", "commit", "-qm", case)
            artifacts = self.root / case
            result = subprocess.run(
                ["bash", str(repo / "scripts/run-ci-checks.sh"), "--job", "frontend-image",
                 "--artifact-dir", str(artifacts)], env=self.env, capture_output=True, text=True
            )
            self.assertEqual(result.returncode == 0, success, result.stderr + result.stdout)
            self.assertEqual((artifacts / "frontend-image.status").read_text().strip(), "PASS" if success else "FAIL")
            owner = (artifacts / "docker-run.txt").read_text().strip()
            self.assertEqual(self.docker("image", "ls", "-q", owner + "-frontend"), "")
            self.assertFalse(list((self.root / "state").rglob(owner)))

    def test_shared_images_live_runs_and_interrupted_recovery(self):
        compose = self.root / "compose.yaml"
        compose.write_text(
            'services:\n  worker:\n    image: "${OWNED_TAG}"\n'
            '    command: ["sleep", "300"]\n    volumes: ["data:/work"]\n'
            'volumes:\n  data: {}\n'
        )
        other = "oe-test-sentinel-" + uuid.uuid4().hex
        sentinel = ["docker", "compose", "-p", other, "-f", str(compose)]
        sentinel_env = dict(self.env, OWNED_TAG=self.base)
        self.addCleanup(subprocess.run, sentinel + ["down", "-v"], env=sentinel_env, check=True)
        subprocess.run(sentinel + ["up", "-d", "--pull", "never"], env=sentinel_env, check=True)
        ready = self.root / "ready"
        # Two jobs use the same built tag. SIGKILL bypasses all shell exit traps.
        script = '''
set -eu
tag="$OE_CI_IMAGE_PREFIX-web"
project="$OE_CI_IMAGE_PREFIX-project"
python3 "$1" image "$tag"
printf '{"services":{}}' | python3 "$1" compose "$project"
docker image tag "$2" "$tag"
export OWNED_TAG="$tag"
docker compose -p "$project" -f "$3" up -d --pull never
docker run --rm --pull never "$tag" true
docker run --rm --pull never "$tag" true
echo "$OE_CI_IMAGE_PREFIX" > "$4"
exec sleep 300
'''
        proc = subprocess.Popen(self.tool("start", "bash", "-c", script, "test", str(HELPER),
                                          self.base, str(compose), str(ready)),
                                env=self.env, start_new_session=True)
        def stop():
            if proc.poll() is None:
                os.killpg(proc.pid, signal.SIGKILL)
            proc.wait()
            subprocess.run(self.tool("recover"), env=self.env, check=True)
        self.addCleanup(stop)
        deadline = time.monotonic() + 60
        while not ready.exists() and proc.poll() is None and time.monotonic() < deadline:
            time.sleep(0.1)
        self.assertTrue(ready.exists(), "first run did not start")
        owner = ready.read_text().strip()
        project_filter = "label=com.docker.compose.project=" + owner + "-project"
        second_run = """
set -eu
tag="$OE_CI_IMAGE_PREFIX-web"
python3 "$1" image "$tag"
docker image tag "$2" "$tag"
docker run --rm --pull never "$tag" true
python3 "$1" finish
"""
        def run_other_job():
            subprocess.run(self.tool("start", "bash", "-c", second_run, "other",
                                     str(HELPER), self.base), env=self.env, check=True)
        run_other_job()
        self.assertTrue(self.docker("ps", "-q", "--filter", project_filter))
        self.assertTrue(self.docker("image", "ls", "-q", owner + "-web"))
        os.killpg(proc.pid, signal.SIGKILL)
        proc.wait()
        run_other_job()
        for kind in ("container", "network", "volume"):
            self.assertEqual(self.docker(kind, "ls", "-q", "--filter", project_filter), "")
        self.assertEqual(self.docker("image", "ls", "-q", owner + "-web"), "")
        self.assertTrue(self.docker("ps", "-q", "--filter", "label=com.docker.compose.project=" + other))


if __name__ == "__main__":
    unittest.main()
