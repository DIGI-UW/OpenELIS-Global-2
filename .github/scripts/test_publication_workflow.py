"""Validate publication and E2E status contracts."""

import json
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

import yaml


ROOT = Path(__file__).resolve().parents[2]


def named_step(job, name):
    return next(step for step in job["steps"] if step.get("name") == name)


class PublicationWorkflowTest(unittest.TestCase):
    def test_remote_workspace_is_validated_and_cleanup_survives_deployment_failure(self):
        workflow = yaml.safe_load((ROOT / ".github/workflows/publish-images.yml").read_text())
        steps = {step.get("name"): step for step in workflow["jobs"]["deploy-testing"]["steps"]}
        deploy = steps["Deploy published images and require readiness"]["run"]
        collect = steps["Collect deployment diagnostics"]["run"]
        cleanup = steps["Remove the deployment working directory"]
        self.assertEqual("always()", cleanup["if"])
        fake = '''#!/usr/bin/env python3
import json, os, sys
from pathlib import Path
with Path(os.environ['CALL_LOG']).open('a') as log:
    log.write(json.dumps([Path(sys.argv[0]).name, *sys.argv[1:]]) + '\\n')
if Path(sys.argv[0]).name == 'ssh':
    if 'mktemp' in sys.argv[-1]:
        print(os.environ['ALLOCATED_PATH'])
    elif sys.argv[-1].startswith('python3 '):
        sys.exit(int(os.environ['DEPLOY_EXIT']))
'''
        for path, exit_code in [("/tmp/openelis-deploy.Abc123Def4", "0"),
                                ("/tmp/openelis-deploy.Abc123Def4", "1"),
                                ("/tmp/openelis-deploy.bad;touch /tmp/other", "0")]:
            with self.subTest(path=path, exit_code=exit_code), tempfile.TemporaryDirectory() as directory:
                root = Path(directory)
                key = root / "id_deploy"
                key.touch()
                for name in ("ssh", "scp"):
                    executable = root / name
                    executable.write_text(fake)
                    executable.chmod(0o755)
                env_file = root / "github-env"
                log = root / "calls.jsonl"
                env = {**os.environ, "PATH": str(root) + os.pathsep + os.environ["PATH"],
                       "GITHUB_ENV": str(env_file), "CALL_LOG": str(log), "ALLOCATED_PATH": path,
                       "DEPLOY_EXIT": exit_code, "DEPLOY_PORT": "22", "DEPLOY_USER": "ubuntu",
                       "DEPLOY_HOST": "test.example.org"}
                def execute(script):
                    return subprocess.run(["bash", "-c", script.replace("~/.ssh/id_deploy", str(key))],
                                          cwd=root, env=env, capture_output=True, text=True)
                result = execute(deploy)
                calls = [json.loads(line) for line in log.read_text().splitlines()]
                if ";" in path:
                    self.assertNotEqual(0, result.returncode)
                    self.assertEqual(1, len(calls), "unsafe allocator output must never reach scp or execution")
                    self.assertFalse(env_file.exists())
                    env["REMOTE_RUN"] = path
                    self.assertEqual(0, execute(cleanup["run"]).returncode)
                    self.assertEqual(calls, [json.loads(line) for line in log.read_text().splitlines()])
                else:
                    self.assertEqual(int(exit_code), result.returncode, result.stderr)
                    self.assertEqual("REMOTE_RUN=" + path + "\n", env_file.read_text())
                    self.assertIn("umask 077; mktemp -d", calls[0][-1])
                    env["REMOTE_RUN"] = path
                    self.assertEqual(0, execute(collect).returncode)
                    self.assertEqual(0, execute(cleanup["run"]).returncode)
                    calls = [json.loads(line) for line in log.read_text().splitlines()]
                    self.assertIn(path + "/diagnostics/.", " ".join(calls[-2]))
                    self.assertEqual("rm -rf -- '" + path + "'", calls[-1][-1])

    def test_release_image_publish_rejects_replacement_and_registry_errors(self):
        workflow = yaml.safe_load((ROOT / ".github/workflows/publish-images.yml").read_text())
        script = next(step["run"] for step in workflow["jobs"]["publish-images"]["steps"]
                      if step.get("name") == "Retag and publish tested image to DockerHub")
        script = script.replace("${{ steps.source.outputs.ghcr_source }}", "source")
        script = script.replace("${{ steps.tags.outputs.tags }}", "target")
        fake = """#!/usr/bin/env python3
import os, sys
from pathlib import Path
args = sys.argv[1:]
mode = os.environ['REGISTRY_MODE']
if args[:2] == ['manifest', 'inspect']:
    if mode in ('missing','unavailable'):
        print('manifest unknown' if mode == 'missing' else 'registry connection refused', file=sys.stderr)
        sys.exit(1)
elif args[:2] == ['image', 'inspect']:
    print('changed' if mode == 'changed' and args[-1] == 'target' else 'original')
elif args[0] == 'push':
    Path(os.environ['PUSH_RECORD']).write_text('pushed')
"""
        for mode, success, pushed in [('missing', True, True), ('identical', True, False),
                                      ('changed', False, False), ('unavailable', False, False)]:
            with self.subTest(mode=mode), tempfile.TemporaryDirectory() as directory:
                root = Path(directory)
                (root / 'docker').write_text(fake)
                (root / 'docker').chmod(0o755)
                record = root / 'pushed'
                env = {**os.environ, 'PATH': str(root) + os.pathsep + os.environ['PATH'],
                       'EVENT_NAME': 'release', 'SOURCE_IMAGE': 'source', 'RUNNER_TEMP': directory,
                       'REGISTRY_MODE': mode, 'PUSH_RECORD': str(record)}
                result = subprocess.run(['bash', '-ec', script], env=env, text=True, capture_output=True, timeout=15)
                self.assertEqual(success, result.returncode == 0, result.stderr)
                self.assertEqual(pushed, record.exists())

    def test_request_builder_passes_configured_namespace_and_rejects_invalid_input(self):
        workflow = yaml.load((ROOT / ".github/workflows/publish-images.yml").read_text(), Loader=yaml.BaseLoader)
        step = next(step for step in workflow["jobs"]["deploy-testing"]["steps"]
                    if step.get("name") == "Validate deployment request")
        images = {service: "test-org/openelis-global-2" + suffix + "@sha256:" + "b" * 64
                  for service, suffix in [("oe.openelis.org", ""), ("db.openelis.org", "-database"),
                                          ("fhir.openelis.org", "-fhir"), ("frontend.openelis.org", "-frontend"),
                                          ("proxy", "-proxy"), ("certs", "-certs"),
                                          ("openelis-analyzer-bridge", "-analyzer-bridge"),
                                          ("astm-simulator", "-analyzer-mock")]}
        env = {**os.environ, "DEPLOY_HOST": "testing.example.org", "DEPLOY_USER": "ubuntu", "DEPLOY_PORT": "22",
               "DOCKERHUB_NAMESPACE": "test-org", "SITE_PATH": "/srv/openelis-testing", "GITHUB_RUN_ID": "123",
               "GITHUB_RUN_ATTEMPT": "2", "READINESS_URL": "https://testing.example.org/health",
               "READINESS_TIMEOUT": "300", "READINESS_JSON_KEY": "status", "READINESS_EXPECTED": '"UP"',
               "IMAGE_MANIFEST": json.dumps({"appSha": "a" * 40, "appBranch": "develop", "images": images})}
        for overrides in ({}, {"IMAGE_MANIFEST": "null"}, {"DOCKERHUB_NAMESPACE": "wrong-org"},
                          {"DEPLOY_HOST": "bad;command"}):
            with self.subTest(overrides=overrides), tempfile.TemporaryDirectory() as directory:
                root = Path(directory)
                (root / ".github").mkdir()
                (root / ".github/scripts").symlink_to(ROOT / ".github/scripts", target_is_directory=True)
                result = subprocess.run(["bash", "-c", step["run"]], cwd=root, env={**env, **overrides},
                                        capture_output=True, text=True)
                if overrides:
                    self.assertNotEqual(0, result.returncode)
                    self.assertFalse((root / "request.json").exists())
                else:
                    self.assertEqual(0, result.returncode, result.stderr)
                    request = json.loads((root / "request.json").read_text())
                    self.assertEqual("test-org", request["dockerhub_namespace"])
                    self.assertEqual("/srv/openelis-testing", request["deploy_path"])
                    self.assertEqual(images, request["manifest"]["images"])

    def test_publication_does_not_require_an_external_workflow_interface(self):
        workflow = yaml.load((ROOT / ".github/workflows/publish-images.yml").read_text(), Loader=yaml.BaseLoader)
        for name, job in workflow["jobs"].items():
            with self.subTest(job=name):
                if "uses" in job:
                    self.assertTrue(job["uses"].startswith("./.github/workflows/"),
                                    "External workflow inputs must not prevent publication from loading")

    def test_publication_takes_no_runner_for_builds_it_cannot_publish(self):
        # Evaluate the actual job condition: only explicitly allowed publication
        # events may allocate a runner. The E2E wait still excludes cancellation.
        workflow = yaml.load((ROOT / ".github/workflows/publish-images.yml").read_text(), Loader=yaml.BaseLoader)
        jobs = workflow["jobs"]
        harness = """
const fs = require('node:fs');
const vm = require('node:vm');
const input = JSON.parse(fs.readFileSync(0, 'utf8'));
console.log(JSON.stringify(Boolean(vm.runInNewContext(input.condition, {github:input.github}, {timeout:1000}))));
"""
        for repository, trigger, event, conclusion, allowed in [
            ("DIGI-UW/OpenELIS-Global-2", "workflow_dispatch", "", "", True),
            ("DIGI-UW/OpenELIS-Global-2", "workflow_run", "push", "success", True),
            ("DIGI-UW/OpenELIS-Global-2", "workflow_run", "release", "success", True),
            ("DIGI-UW/OpenELIS-Global-2", "workflow_run", "pull_request", "success", False),
            ("DIGI-UW/OpenELIS-Global-2", "workflow_run", "pull_request_target", "success", False),
            ("DIGI-UW/OpenELIS-Global-2", "workflow_run", "schedule", "success", False),
            ("DIGI-UW/OpenELIS-Global-2", "workflow_run", "push", "in_progress", False),
            ("other/fork", "workflow_dispatch", "", "", False),
        ]:
            with self.subTest(repository=repository, trigger=trigger, event=event, conclusion=conclusion):
                github = {"repository": repository, "event_name": trigger,
                          "event": {"workflow_run": {"event": event, "conclusion": conclusion}}}
                result = subprocess.run([os.environ.get("NODE_BINARY", "node"), "-e", harness],
                                        input=json.dumps({"condition": jobs["setup"]["if"], "github": github}),
                                        capture_output=True, text=True, check=True, timeout=10)
                self.assertEqual(allowed, json.loads(result.stdout))
        self.assertIn("github.event.workflow_run.conclusion != 'cancelled'", jobs["wait-for-e2e-checkpoint"]["if"])
        self.assertIn("needs.setup.result != 'skipped'", jobs["deployment-summary"]["if"])

    def test_reporter_posts_the_build_status_consumed_by_publication(self):
        workflow = yaml.load((ROOT / ".github/workflows/e2e-tests.yml").read_text(), Loader=yaml.BaseLoader)
        for job, step, state in (("setup", "Post pending checkpoint status", "pending"),
                                 ("e2e-gate", "Update checkpoint status", "success")):
            script = named_step(workflow["jobs"][job], step)["with"]["script"]
            script = script.replace("${{ github.event.workflow_run.id }}", "123")
            script = script.replace("${{ github.event.workflow_run.run_attempt }}", "2")
            script = script.replace("${{ steps.gate.outcome }}", "success")
            script = script.replace("${{ needs.setup.outputs.artifact_source_mode }}", "cross_run")
            script = script.replace("${{ needs.setup.outputs.is_fork }}", "false")
            script = script.replace("${{ needs.setup.outputs.skip_kind }}", "")
            script = script.replace("${{ toJSON(needs.setup.outputs.skip_description) }}", '""')
            script = script.replace("${{ needs.setup.outputs.stack_top }}", "false")
            script = script.replace("${{ needs.setup.outputs.stack_number }}", "")
            harness = """
const assert = require('node:assert/strict');
const posted = [];
const context = {serverUrl:'https://github.com', repo:{owner:'test',repo:'test'}, runId:456};
const github = {rest:{repos:{createCommitStatus:async status => {
  posted.push(status);
  if (status.context === process.env.FAIL_CONTEXT) throw new Error('status API unavailable');
}}}};
(async () => {
let failure;
try {
""" + script + """
} catch (error) { failure = error; }
assert.deepEqual(posted.map(status => status.context),
  ['03 Checkpoint - E2E', '03 Checkpoint - E2E / build-123-2']);
assert.ok(posted.every(status => status.state === process.env.EXPECTED_STATE));
assert.equal(Boolean(failure), Boolean(process.env.FAIL_CONTEXT));
})().catch(error => { console.error(error); process.exitCode = 1; });
"""
            for failed_context in ("", "03 Checkpoint - E2E", "03 Checkpoint - E2E / build-123-2"):
                with self.subTest(job=job, failed_context=failed_context):
                    subprocess.run([os.environ.get("NODE_BINARY", "node"), "-e", harness], check=True, cwd=ROOT,
                                   env={**os.environ, "FAIL_CONTEXT": failed_context,
                                        "EXPECTED_STATE": state})

    def test_gate_passes_only_when_the_suites_passed_or_were_skipped_by_scope(self):
        workflow = yaml.load((ROOT / ".github/workflows/e2e-tests.yml").read_text(), Loader=yaml.BaseLoader)
        gate = named_step(workflow["jobs"]["e2e-gate"], "Enforce E2E results")
        self.assertNotIn("${{", gate["run"], "the build artifact's values reach the script as data only")
        same_repo = {"SETUP_RESULT": "success", "SKIP": "false", "IS_FORK": "false", "ARTIFACT_MODE": "cross_run",
                     "PUBLISH_RESULT": "skipped", "EXECUTOR_RESULT": "success"}
        fork = {**same_repo, "IS_FORK": "true", "ARTIFACT_MODE": "same_run", "PUBLISH_RESULT": "success"}
        skipped = {**same_repo, "SKIP": "true", "ARTIFACT_MODE": "skipped", "EXECUTOR_RESULT": "skipped"}
        failed_context = {"SETUP_RESULT": "failure", "SKIP": "", "IS_FORK": "", "ARTIFACT_MODE": "",
                          "PUBLISH_RESULT": "skipped", "EXECUTOR_RESULT": "skipped"}
        for label, values, passes in [
            ("suites passed", same_repo, True),
            ("suite failed", {**same_repo, "EXECUTOR_RESULT": "failure"}, False),
            ("suite cancelled", {**same_repo, "EXECUTOR_RESULT": "cancelled"}, False),
            ("suites never started", {**same_repo, "EXECUTOR_RESULT": "skipped"}, False),
            ("build produced no images", {**same_repo, "ARTIFACT_MODE": "none", "EXECUTOR_RESULT": "skipped"}, False),
            ("fork suites passed", fork, True),
            ("fork suite failed", {**fork, "EXECUTOR_RESULT": "failure"}, False),
            ("fork image publish failed", {**fork, "PUBLISH_RESULT": "failure", "EXECUTOR_RESULT": "skipped"}, False),
            ("suites skipped by scope", skipped, True),
            ("skip not confirmed by a finished context", {**skipped, "SETUP_RESULT": "failure"}, False),
            ("context failed", failed_context, False),
        ]:
            with self.subTest(case=label):
                self.assertEqual(set(values), set(gate["env"]) - {"SKIP_DESCRIPTION"})
                result = subprocess.run(["bash", "-e", "-c", gate["run"]], capture_output=True, text=True,
                                        env={**os.environ, "SKIP_DESCRIPTION": "", **values})
                self.assertEqual(passes, result.returncode == 0, result.stdout + result.stderr)

    def test_final_status_is_posted_whatever_the_gate_decides(self):
        workflow = yaml.load((ROOT / ".github/workflows/e2e-tests.yml").read_text(), Loader=yaml.BaseLoader)
        job = workflow["jobs"]["e2e-gate"]
        self.assertIn("always()", job["if"])
        for name in ("Checkout scope script", "Update checkpoint status"):
            self.assertIn("always()", named_step(job, name)["if"])

    def test_reporter_holds_lower_stack_members_until_the_top_reports_to_them(self):
        workflow = yaml.load((ROOT / ".github/workflows/e2e-tests.yml").read_text(), Loader=yaml.BaseLoader)
        script = named_step(workflow["jobs"]["e2e-gate"], "Update checkpoint status")["with"]["script"]
        # The fake API: posted statuses are printed as JSON; the stack's open pull
        # requests and each compare result come from the environment.
        harness = """
const posted = [];
const context = {serverUrl:'https://github.com', repo:{owner:'test',repo:'test'}, runId:456};
const core = {info: () => {}};
const members = JSON.parse(process.env.MEMBERS || '[]');
const compares = JSON.parse(process.env.COMPARES || '{}');
const github = {
  paginate: async () => members,
  rest: {
    pulls: {list: 'list'},
    repos: {
      createCommitStatus: async status => { posted.push(status); },
      compareCommitsWithBasehead: async ({basehead}) => ({data: {status: compares[basehead.split('...')[0]] || 'diverged'}}),
    },
  },
};
(async () => {
__SCRIPT__
process.stdout.write(JSON.stringify(posted));
})().catch(error => { console.error(error); process.exitCode = 1; });
"""
        main = "03 Checkpoint - E2E"
        build = "03 Checkpoint - E2E / build-123-2"
        passed = "All Playwright, Cypress, and analyzer-harness suites passed"
        waiting = "Stacked PR 3 of 20 (stack #4533); waiting for the top of the stack to run E2E"
        members = json.dumps([
            {"number": 4531, "head": {"sha": "low1"}, "stack": {"number": 4533, "position": 1, "size": 20}},
            {"number": 4540, "head": {"sha": "stale"}, "stack": {"number": 4533, "position": 10, "size": 20}},
            {"number": 4552, "head": {"sha": "topsha"}, "stack": {"number": 4533, "position": 20, "size": 20}},
        ])
        compares = json.dumps({"low1": "ahead", "stale": "diverged"})
        cases = [
            ("documentation-only pull request",
             {"gate": "success", "mode": "skipped", "kind": "outside", "description": '"No changed file reaches the E2E stack; E2E suites skipped"',
              "top": "false", "stack": "", "members": "[]"},
             [("topsha", main, "success", "No changed file reaches the E2E stack; E2E suites skipped"),
              ("topsha", build, "success", "No changed file reaches the E2E stack; E2E suites skipped")]),
            ("pull request below the top of a stack",
             {"gate": "success", "mode": "skipped", "kind": "stack", "description": json.dumps(waiting),
              "top": "false", "stack": "", "members": "[]"},
             [("topsha", main, "pending", waiting), ("topsha", build, "success", waiting)]),
            ("top of a stack passes",
             {"gate": "success", "mode": "cross_run", "kind": "", "description": '""',
              "top": "true", "stack": "4533", "members": members},
             [("topsha", main, "success", passed), ("topsha", build, "success", passed),
              ("low1", main, "success", f"Top of stack #4533: {passed}")]),
            ("top of a stack fails",
             {"gate": "failure", "mode": "cross_run", "kind": "", "description": '""',
              "top": "true", "stack": "4533", "members": members},
             [("topsha", main, "failure", "One or more E2E suites failed"),
              ("topsha", build, "failure", "One or more E2E suites failed"),
              ("low1", main, "failure", "Top of stack #4533: One or more E2E suites failed")]),
        ]
        for label, values, expected in cases:
            with self.subTest(case=label):
                rendered = (script
                            .replace("${{ github.event.workflow_run.id }}", "123")
                            .replace("${{ github.event.workflow_run.run_attempt }}", "2")
                            .replace("${{ needs.setup.outputs.status_sha }}", "topsha")
                            .replace("${{ needs.setup.outputs.is_fork }}", "false")
                            .replace("${{ steps.gate.outcome }}", values["gate"])
                            .replace("${{ needs.setup.outputs.artifact_source_mode }}", values["mode"])
                            .replace("${{ needs.setup.outputs.skip_kind }}", values["kind"])
                            .replace("${{ toJSON(needs.setup.outputs.skip_description) }}", values["description"])
                            .replace("${{ needs.setup.outputs.stack_top }}", values["top"])
                            .replace("${{ needs.setup.outputs.stack_number }}", values["stack"]))
                self.assertNotIn("${{", rendered, "every workflow expression in the reporter must be substituted here")
                result = subprocess.run([os.environ.get("NODE_BINARY", "node"), "-e", harness.replace("__SCRIPT__", rendered)],
                                        check=True, cwd=ROOT, capture_output=True, text=True,
                                        env={**os.environ, "MEMBERS": values["members"], "COMPARES": compares})
                posted = [(s["sha"], s["context"], s["state"], s["description"]) for s in json.loads(result.stdout)]
                self.assertEqual(posted, expected)


if __name__ == "__main__":
    unittest.main()
