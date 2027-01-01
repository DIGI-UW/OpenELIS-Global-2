"""Keep workflow token scope and action pinning from regressing."""

from pathlib import Path
import re
import unittest

import yaml


ROOT = Path(__file__).resolve().parents[2]
WORKFLOWS = sorted((ROOT / ".github/workflows").glob("*.yml"))
ACTIONS = sorted((ROOT / ".github/actions").glob("*/action.yml"))

# Every write permission a job may hold. Adding one is a reviewed change here.
ALLOWED_WRITES = {
    ("backend.yml", "publish-coverage", "contents"),
    ("build-installer.yml", "build-installer-and-upload-installer", "contents"),
    ("codeql.yml", "analyze", "security-events"),
    ("e2e-cache-cleanup.yml", "cleanup", "packages"),
    ("e2e-playwright.yml", "shared-build", "packages"),
    ("e2e-tests.yml", "fork-image-publish", "packages"),
    ("e2e-tests.yml", "set-pending-status", "statuses"),
    ("e2e-tests.yml", "report-status", "statuses"),
    ("label-merge-conflict.yml", "auto-label", "issues"),
    ("label-merge-conflict.yml", "auto-label", "pull-requests"),
    ("publish-dev-support-images.yml", "build-and-push", "packages"),
    ("publish-images.yml", "release-manifest", "contents"),
    ("spec-pages.yml", "deploy", "contents"),
    # Top level: the file has one job that only publishes a commit status.
    ("submodule-pins.yml", None, "statuses"),
}


def load(path):
    return yaml.load(path.read_text(), Loader=yaml.BaseLoader)


class WorkflowSecurityTest(unittest.TestCase):
    def test_every_workflow_declares_top_level_permissions(self):
        for path in WORKFLOWS:
            with self.subTest(workflow=path.name):
                self.assertIsInstance(load(path).get("permissions"), dict)

    def test_write_permissions_are_listed(self):
        for path in WORKFLOWS:
            workflow = load(path)
            scopes = [(None, workflow.get("permissions", {}))]
            scopes += [(name, job.get("permissions", {})) for name, job in workflow["jobs"].items()]
            for job, permissions in scopes:
                with self.subTest(workflow=path.name, job=job):
                    self.assertIsInstance(permissions, dict, "read-all and write-all are not allowed")
                    for scope, level in permissions.items():
                        if level == "write":
                            self.assertIn((path.name, job, scope), ALLOWED_WRITES)

    def test_external_actions_are_pinned_to_a_commit(self):
        for path in WORKFLOWS + ACTIONS:
            for spec in re.findall(r"^\s*(?:- )?uses:\s*(\S+)", path.read_text(), re.M):
                if not spec.startswith("./"):
                    with self.subTest(file=path.name, action=spec):
                        self.assertRegex(spec, r"@[0-9a-f]{40}$")

    def test_secrets_are_not_inherited(self):
        for path in WORKFLOWS:
            with self.subTest(workflow=path.name):
                self.assertNotIn("secrets: inherit", path.read_text())


if __name__ == "__main__":
    unittest.main()
