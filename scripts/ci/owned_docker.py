"""Track Docker resources created by one invocation of the local CI runner."""
import fcntl
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import uuid


def docker(*args):
    return subprocess.check_output(["docker", *args], text=True).splitlines()


def cleanup(run):
    projects = sorted(run.glob("project.*"))
    images = sorted(run.glob("image.*"))
    for entry in projects:
        project = entry.name.removeprefix("project.")
        validate_name(run, project)
        selector = f"label=com.docker.compose.project={project}"
        for kind in ("container", "network", "volume"):
            args = ["-a"] if kind == "container" else []
            ids = docker(kind, "ls", *args, "-q", "--filter", selector)
            if ids:
                options = ["-f", "-v"] if kind == "container" else []
                docker(kind, "rm", *options, *ids)
    for entry in images:
        tag = entry.name.removeprefix("image.")
        validate_name(run, tag)
        if docker("image", "ls", "-q", tag):
            docker("image", "rm", tag)
    for entry in projects + images:
        entry.unlink()
    run.rmdir()


def state_root():
    state = Path(os.environ.get("XDG_STATE_HOME") or Path.home() / ".local/state")
    return state / "openelis/local-ci"


def start(args):
    daemon, = docker("info", "--format", "{{.ID}}")
    if not daemon.strip():
        raise ValueError("Docker daemon identity unavailable")
    root = state_root() / hashlib.sha256(daemon.encode()).hexdigest()
    root.mkdir(mode=0o700, parents=True, exist_ok=True)
    # Serialize discovery and creation. Workers keep their own lease across exec,
    # so a killed parent cannot make an executing child lane eligible for cleanup.
    with (root / "registry.lock").open("a") as registry:
        fcntl.flock(registry, fcntl.LOCK_EX)
        for previous in sorted(root.glob("oe2-ci-*")):
            try:
                fd = os.open(previous, os.O_RDONLY)
            except FileNotFoundError:
                continue
            try:
                try:
                    fcntl.flock(fd, fcntl.LOCK_EX | fcntl.LOCK_NB)
                except BlockingIOError:
                    continue
                if previous.exists():
                    print(f"Cleaning interrupted local CI run {previous.name}", file=sys.stderr)
                    cleanup(previous)
            finally:
                os.close(fd)
        if not args:
            return
        run = root / f"oe2-ci-{uuid.uuid4().hex}"
        run.mkdir(mode=0o700)
        fd = os.open(run, os.O_RDONLY)
        fcntl.flock(fd, fcntl.LOCK_EX)
        os.set_inheritable(fd, True)
    os.environ["OE_CI_DOCKER_RUN"] = str(run)
    os.environ["OE_CI_IMAGE_PREFIX"] = run.name
    os.execvp(args[0], args)


def validate_name(run, name):
    if not name.startswith(run.name + "-") or not re.fullmatch(r"[a-z0-9:-]+", name):
        raise ValueError(f"Unexpected Docker resource outside this run: {name}")


def remember(run, kind, name):
    validate_name(run, name)
    if kind == "image" and ":" not in name:
        name += ":latest"
    (run / f"{kind}.{name}").touch()


def main():
    command, *args = sys.argv[1:]
    if command == "start":
        start(args)
        return
    if command == "recover":
        if any(state_root().glob("*/oe2-ci-*")):
            start([])
        return
    run = Path(os.environ["OE_CI_DOCKER_RUN"])
    if not re.fullmatch(r"oe2-ci-[0-9a-f]{32}", run.name) or run.parent.parent != state_root():
        raise ValueError(f"Invalid local CI state directory: {run}")
    if command == "finish":
        cleanup(run)
    elif command == "image":
        remember(run, "image", args[0])
    elif command == "compose":
        remember(run, "project", args[0])
        for service in json.load(sys.stdin)["services"].values():
            if "build" in service:
                remember(run, "image", service["image"])
    else:
        raise ValueError(command)


if __name__ == "__main__":
    main()
