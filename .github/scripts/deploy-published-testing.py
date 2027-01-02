#!/usr/bin/env python3
"""Deploy a develop commit's own compose stack with its published images."""

import argparse
import base64
import datetime
import fcntl
import functools
import importlib.util
import json
import os
import pathlib
import re
import secrets
import shutil
import ssl
import subprocess
import sys
import tarfile
import tempfile
import time
import urllib.parse
import urllib.request


APP_REPOSITORY = "https://github.com/DIGI-UW/OpenELIS-Global-2.git"
PROJECT = "openelis-testing"
SERVICES = {
    "oe.openelis.org": "openelis-global-2",
    "db.openelis.org": "openelis-global-2-database",
    "fhir.openelis.org": "openelis-global-2-fhir",
    "frontend.openelis.org": "openelis-global-2-frontend",
    "proxy": "openelis-global-2-proxy",
    "certs": "openelis-global-2-certs",
    "openelis-analyzer-bridge": "openelis-global-2-analyzer-bridge",
    "astm-simulator": "openelis-global-2-analyzer-mock",
}
SEED_SCRIPT = "projects/analyzer-harness/seed-analyzers.sh"
BUNDLE_FILES = (
    "docker-compose.yml",
    "docker-compose.analyzers.yml",
    "volume/properties/common.properties",
    SEED_SCRIPT,
)
PAIRING_CODE = "ANALYZER_BRIDGE_PAIRING_CODE"
DEFAULT_MOCK_URL = "http://127.0.0.1:8085"
SMOKE_ANALYZER = "Cepheid GeneXpert (ASTM Mode)"
SMOKE_DESTINATION = "tcp://openelis-analyzer-bridge:12001"
SMOKE_SENDER_ID = "OE2-TEST-GENEXPERT"
TEST_USER = "admin"
TEST_PASS = "adminADMIN!"


def validate_manifest(manifest, namespace="itechuw"):
    if not isinstance(namespace, str) or not re.fullmatch(r"[a-z0-9][a-z0-9_-]*", namespace):
        raise ValueError("Invalid DockerHub namespace")
    if not isinstance(manifest, dict):
        raise ValueError("Manifest must be a JSON object")
    sha = manifest.get("appSha")
    if not isinstance(sha, str) or not re.fullmatch(r"[0-9a-f]{40}", sha):
        raise ValueError("Manifest must identify the tested application commit")
    if manifest.get("appBranch") != "develop":
        raise ValueError("Testing requires a develop image manifest")
    images = manifest.get("images")
    if not isinstance(images, dict) or set(images) != set(SERVICES):
        raise ValueError("Manifest must include exactly the published application images")
    for service, repository in SERVICES.items():
        reference = images[service]
        if not isinstance(reference, str) or not re.fullmatch(
                re.escape(namespace + "/" + repository) + r"@sha256:[0-9a-f]{64}", reference):
            raise ValueError(f"{service} must use a published DockerHub image digest")
    return manifest


def run(args, cwd, capture=False, env=None):
    return subprocess.run(args, cwd=cwd, env=env, check=True, text=True,
                          stdout=subprocess.PIPE if capture else None).stdout


def require_current_candidate(sha, cwd):
    head = run(["git", "ls-remote", APP_REPOSITORY, "refs/heads/develop"], cwd, True).split()
    if len(head) != 2 or head != [sha, "refs/heads/develop"]:
        raise ValueError("Candidate is no longer develop HEAD; refusing an obsolete deployment")


def write_json(path, value):
    temporary = path.with_suffix(path.suffix + ".tmp")
    temporary.write_text(json.dumps(value, indent=2) + "\n", encoding="utf-8")
    temporary.replace(path)


def require_stack_owner(site_dir):
    containers = run(["docker", "ps", "--filter", "publish=80", "--filter", "publish=443",
                      "--format", "{{.ID}}"], site_dir, True).split()
    if not containers:
        return
    for container in json.loads(run(["docker", "inspect", *containers], site_dir, True)):
        labels = container.get("Config", {}).get("Labels") or {}
        if labels.get("com.docker.compose.project") != PROJECT:
            raise ValueError("Ports 80/443 belong to another Docker stack; an explicit cutover is required")


def unpack_release(bundle, site_dir, sha):
    releases = site_dir / "releases"
    releases.mkdir(exist_ok=True)
    release = releases / sha
    if release.exists():
        missing = [name for name in BUNDLE_FILES if not (release / name).is_file()]
        if missing:
            raise ValueError("Existing release is incomplete; refusing to replace mounted files: " + ", ".join(missing))
        return release
    with tempfile.TemporaryDirectory(prefix="unpack-", dir=releases) as staging:
        staging = pathlib.Path(staging)
        with tarfile.open(bundle) as archive:
            archive.extractall(staging, filter="data")
        missing = [name for name in BUNDLE_FILES if not (staging / name).is_file()]
        if missing:
            raise ValueError("Deployment bundle is missing " + ", ".join(missing))
        # The search index is runtime state; every release shares the site's copy.
        lucene = site_dir / "lucene"
        lucene.mkdir(exist_ok=True)
        (staging / "volume/lucene").symlink_to(lucene, target_is_directory=True)
        # Catalog uploads belong to the site, not to a disposable release.
        configuration = site_dir / "configuration"
        configuration.mkdir(exist_ok=True)
        catalog = configuration / "backend"
        # A new site uses the defaults packaged in its OE image. Existing
        # uploaded catalogs remain site-owned and survive release changes.
        catalog.mkdir(exist_ok=True)
        (staging / "configuration").symlink_to(configuration, target_is_directory=True)
        staging.rename(release)
        staging.mkdir()
    return release


def compose_command(site_dir, release, override=None):
    command = ["docker", "compose", "-p", PROJECT, "--project-directory", str(release),
               "--env-file", str(site_dir / ".env"),
               "-f", str(release / "docker-compose.yml"), "-f", str(release / "docker-compose.analyzers.yml")]
    site_overlay = site_dir / "docker-compose.site.yml"
    if site_overlay.is_file():
        command += ["-f", str(site_overlay)]
    return command + (["-f", str(override)] if override else [])


def read_env_file(path):
    """Read KEY=VALUE lines the way Compose reads an env file, minus interpolation."""
    environment = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, value = line.removeprefix("export ").split("=", 1)
        value = value.strip()
        if len(value) >= 2 and value[0] == value[-1] and value[0] in "'\"":
            value = value[1:-1]
        else:
            value = re.sub(r"\s+#.*$", "", value)
        environment[key.strip()] = value
    return environment


def ensure_pairing_code(site_dir):
    """Give the site the code OpenELIS and the Analyzer Bridge pair with, once, kept across deploys."""
    env_file = site_dir / ".env"
    if read_env_file(env_file).get(PAIRING_CODE):
        return
    text = env_file.read_text(encoding="utf-8")
    separator = "" if not text or text.endswith("\n") else "\n"
    env_file.write_text(f"{text}{separator}{PAIRING_CODE}={secrets.token_hex(16)}\n", encoding="utf-8")


def site_settings(site_dir, release):
    # Prefer Compose's own parse, which handles quoting and interpolation as it does for the stack.
    # Older Compose releases without `config --environment` fail on it, so fall back to reading the
    # site's env file directly: quotes and trailing comments are handled, interpolation is not.
    try:
        output = run(compose_command(site_dir, release) + ["config", "--environment"], site_dir, True)
        environment = dict(line.split("=", 1) for line in output.splitlines() if "=" in line)
    except subprocess.CalledProcessError:
        environment = read_env_file(site_dir / ".env")
    password_file = pathlib.Path(environment.get("OE_INITIAL_ADMIN_PASSWORD_FILE") or "./secrets/initial-admin-password")
    if not password_file.is_absolute():
        password_file = site_dir / password_file
    password_file = password_file.resolve()
    bootstrap_value = password_file.read_text(encoding="utf-8").strip() if password_file.is_file() else ""
    if not bootstrap_value:
        raise ValueError("Configure a nonempty, persistent OE_INITIAL_ADMIN_PASSWORD_FILE on the server")
    return {
        "TEST_USER": environment.get("TEST_USER") or environment.get("OE_ADMIN_USERNAME") or TEST_USER,
        "TEST_PASS": environment.get("TEST_PASS") or environment.get("OE_ADMIN_PASSWORD")
                     or bootstrap_value,
        "MOCK_URL": "http://127.0.0.1:" + (environment.get("ASTM_SIMULATOR_HTTP_PORT") or "8085"),
        "OE_INITIAL_ADMIN_PASSWORD_FILE": str(password_file),
    }


def smoke_accession(run_id):
    digits = re.sub(r"\D", "", run_id)
    return "DEV019" + digits.zfill(14)[-14:]


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, request, response, code, message, headers, url):
        return None


def http_json(method, url, body=None, username=TEST_USER, password=TEST_PASS, auth_origin=None):
    headers = {"Content-Type": "application/json"}
    if auth_origin is not None and url.startswith(auth_origin + "/"):
        if urllib.parse.urlsplit(url).scheme != "https":
            raise ValueError("Deployment credentials require verified HTTPS")
        token = base64.b64encode(f"{username}:{password}".encode()).decode()
        headers["Authorization"] = "Basic " + token
    request = urllib.request.Request(url, method=method, data=None if body is None else json.dumps(body).encode(),
                                     headers=headers)
    opener = urllib.request.build_opener(NoRedirect(), urllib.request.HTTPSHandler(context=ssl.create_default_context()))
    with opener.open(request, timeout=30) as response:
        return json.load(response)


def smoke_analyzer(analyzers):
    """The smoke test's analyzer, refused with the reason when it cannot receive a result."""
    matches = [item for item in analyzers if item.get("name") == SMOKE_ANALYZER]
    if len(matches) != 1:
        raise RuntimeError(f"expected one analyzer named {SMOKE_ANALYZER!r}; found {len(matches)}")
    analyzer = matches[0]
    if analyzer.get("status") != "ACTIVE" or not analyzer.get("bridgeConnectionId"):
        raise RuntimeError(
            f"{SMOKE_ANALYZER} cannot receive the smoke result: status {analyzer.get('status')}, "
            f"profile {analyzer.get('profileId') or 'none'}, "
            f"Bridge connection {analyzer.get('bridgeConnectionId') or 'none'}")
    return analyzer


def verify_analyzer_delivery(api_base, mock_url, accession, http=http_json, sleep=time.sleep, timeout=120):
    analyzer_id = smoke_analyzer(http("GET", api_base + "/analyzer/analyzers").get("analyzers", []))["id"]
    pushed = http("POST", mock_url + "/simulate/fixture/genexpert_astm/hivvl/quantified",
                  {"destination": SMOKE_DESTINATION, "sample_id": accession, "sender_id": SMOKE_SENDER_ID})
    if pushed.get("pushed") != 1:
        raise RuntimeError(f"Mock did not deliver the smoke result: {pushed}")
    deadline = time.monotonic() + timeout
    while True:
        response = http("GET", f"{api_base}/AnalyzerResults?id={analyzer_id}")
        # The review list is paged by accession; read the page that holds this one.
        page = next((term["value"] for term in response.get("paging", {}).get("searchTermToPage", [])
                     if term.get("id") == accession), "1")
        if page != "1":
            response = http("GET", f"{api_base}/AnalyzerResults?id={analyzer_id}&page={page}")
        rows = [row for row in response.get("resultList", []) if row.get("accessionNumber") == accession]
        if rows:
            return {"accession": accession, "rows": len(rows)}
        if time.monotonic() >= deadline:
            raise RuntimeError(f"analyzer result {accession} never reached OpenELIS: {response}")
        sleep(3)


PRUNE_IMAGE = "alpine:3.21"


def prune_releases(site_dir, current, previous, diagnostics=None):
    """Remove releases other than the current and previous one.

    This runs after the deployment is ready, so it never fails it. Containers can leave
    files in an old release that the deploy user cannot delete (testing, 2026-10-20:
    "[Errno 13] Permission denied: 'backend'"); such a release is removed through
    Docker, and one that still cannot be removed is reported and left in place.
    """
    releases = site_dir / "releases"
    keep = {current.resolve()} | ({pathlib.Path(previous).resolve()} if previous else set())
    warnings = []
    for release in releases.iterdir():
        if release.resolve() in keep:
            continue
        try:
            shutil.rmtree(release)
            continue
        except OSError:
            pass
        try:
            run(["docker", "run", "--rm", "-v", f"{releases}:/releases", PRUNE_IMAGE,
                 "rm", "-rf", f"/releases/{release.name}"], site_dir)
        except (OSError, subprocess.CalledProcessError) as error:
            warnings.append(f"could not remove old release {release}: {error}")
    for warning in warnings:
        print(f"Warning: {warning}", flush=True)
    if warnings and diagnostics is not None:
        (diagnostics / "prune-warnings.txt").write_text("\n".join(warnings) + "\n", encoding="utf-8")


def deploy(request, diagnostics, bundle):
    manifest = validate_manifest(request["manifest"], request.get("dockerhub_namespace", "itechuw"))
    spec = importlib.util.spec_from_file_location("readiness", pathlib.Path(__file__).with_name("check-readiness.py"))
    readiness = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(readiness)
    contract = request["readiness"]
    readiness.validate_contract(**contract)
    if urllib.parse.urlsplit(contract["url"]).scheme != "https" or contract.get("insecure"):
        raise ValueError("Testing deployment requires verified HTTPS")
    site_dir = pathlib.Path(request["deploy_path"]).resolve()
    if not (site_dir / ".env").is_file():
        raise ValueError("The server must have an existing configured .env")
    state_dir = site_dir / ".openelis-ci"
    override = state_dir / "deployment-images.json"
    target_path = state_dir / "target.json"
    origin = "{0.scheme}://{0.netloc}".format(urllib.parse.urlsplit(contract["url"]))
    release = None
    try:
        require_current_candidate(manifest["appSha"], site_dir)
        require_stack_owner(site_dir)
        state_dir.mkdir(exist_ok=True)
        release = unpack_release(bundle, site_dir, manifest["appSha"])
        ensure_pairing_code(site_dir)
        settings = site_settings(site_dir, release)
        mock_url = request.get("mock_url", settings["MOCK_URL"])
        # Stage on the same filesystem so promotion is atomic.
        with tempfile.TemporaryDirectory(prefix="candidate-", dir=state_dir) as candidate_dir:
            candidate_override = pathlib.Path(candidate_dir) / override.name
            write_json(candidate_override, {"services": {service: {"image": image}
                                                        for service, image in manifest["images"].items()},
                                            "secrets": {"initial-admin-password": {
                                                "file": settings["OE_INITIAL_ADMIN_PASSWORD_FILE"]}}})
            run(compose_command(site_dir, release, candidate_override) + ["pull"], site_dir)
            require_current_candidate(manifest["appSha"], site_dir)
            require_stack_owner(site_dir)
            if override.is_file():
                shutil.copy2(override, diagnostics / "previous-images.json")
            candidate_override.replace(override)
        previous_release = None
        if target_path.is_file():
            shutil.copy2(target_path, diagnostics / "previous-target.json")
            previous_release = json.loads(target_path.read_text(encoding="utf-8")).get("release")
            target_path.unlink()
        compose = compose_command(site_dir, release, override)
        run(compose + ["up", "-d"], site_dir)
        images = {}
        for service, reference in manifest["images"].items():
            container = run(compose + ["ps", "--all", "--quiet", service], site_dir, True).strip()
            if not container or "\n" in container:
                raise ValueError(f"Expected one container for {service}")
            actual = json.loads(run(["docker", "inspect", container], site_dir, True))[0]
            expected = json.loads(run(["docker", "image", "inspect", reference], site_dir, True))[0]
            if actual["Image"] != expected["Id"]:
                raise ValueError(f"Selected {service} does not match the published image")
            if service == "certs":
                if actual["State"].get("Status") != "exited" or actual["State"].get("ExitCode") != 0:
                    raise ValueError("Certificate initializer did not complete successfully")
            elif not actual["State"]["Running"]:
                raise ValueError(f"Expected running service {service}")
            images[service] = {"reference": reference, "imageId": actual["Image"]}
        report = readiness.wait_until_ready(**contract)
        write_json(diagnostics / "readiness.json", report)
        if not report["ready"]:
            raise RuntimeError("Application did not become ready; inspect deployment diagnostics")
        page_report = readiness.wait_until_ready(**{**contract, "url": origin + "/"}, check=readiness.probe_page)
        write_json(diagnostics / "page-readiness.json", page_report)
        if not page_report["ready"]:
            raise RuntimeError(f"The web interface did not load ({page_report['reason']}); check the proxy's route to "
                               "the frontend")
        seed_environment = {**os.environ, **settings, "DEV_STACK_TLS": "verified"}
        if os.environ.get("SSL_CERT_FILE"):
            seed_environment["CURL_CA_BUNDLE"] = os.environ["SSL_CERT_FILE"]
        run(["env", "BASE_URL=" + origin, "MOCK_URL=" + mock_url,
             "bash", str(release / SEED_SCRIPT), "--ensure-connections", "--no-mock-network"],
            release, env=seed_environment)
        authenticated_http = functools.partial(http_json, username=settings["TEST_USER"],
                                               password=settings["TEST_PASS"], auth_origin=origin)
        delivery = verify_analyzer_delivery(origin + "/api/OpenELIS-Global/rest", mock_url,
                                            smoke_accession(request["run_id"]), http=authenticated_http)
        target = {"instance": "testing", "state": "ready", "appSha": manifest["appSha"],
                  "appBranch": manifest["appBranch"], "release": str(release), "images": images,
                  "deploymentId": request["run_id"],
                  "deployedAt": datetime.datetime.now(datetime.timezone.utc).isoformat(),
                  "verification": {"readiness": report, "page": page_report, "url": contract["url"], "analyzerDelivery": delivery}}
        write_json(target_path, target)
        write_json(diagnostics / "target.json", target)
        prune_releases(site_dir, release, previous_release, diagnostics)
        run(["docker", "image", "prune", "--all", "--force"], site_dir)
        print(f"Testing is ready at {manifest['appSha']}", flush=True)
    finally:
        if release is None:
            (diagnostics / "compose-status.txt").write_text("No release was unpacked.\n", encoding="utf-8")
        else:
            status_compose = compose_command(site_dir, release)
            for filename, args in [("compose-status.txt", ["ps", "--all"]),
                                   ("service-logs.txt", ["logs", "--no-color", "--tail", "250", *SERVICES])]:
                with (diagnostics / filename).open("w", encoding="utf-8") as output:
                    subprocess.run(status_compose + args, cwd=site_dir, stdout=output,
                                   stderr=subprocess.STDOUT, check=False)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("request", type=pathlib.Path)
    args = parser.parse_args()
    run_dir = args.request.resolve().parent
    diagnostics = run_dir / "diagnostics"
    diagnostics.mkdir(exist_ok=True)
    try:
        request = json.loads(args.request.read_text(encoding="utf-8"))
        site_dir = pathlib.Path(request["deploy_path"]).resolve()
        if not (site_dir / ".env").is_file():
            raise ValueError("The server must have an existing configured .env")
        state_dir = site_dir / ".openelis-ci"
        state_dir.mkdir(mode=0o700, exist_ok=True)
        with (state_dir / "deploy.lock").open("a", encoding="utf-8") as lock:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
            deploy(request, diagnostics, run_dir / "deploy-bundle.tgz")
    except Exception as error:
        (diagnostics / "failure.txt").write_text(str(error) + "\n", encoding="utf-8")
        print(f"Deployment failed: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
