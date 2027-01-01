# CI and deployment secrets

The managed store for CI secrets is GitHub Actions **environment secrets**. A
secret is readable only by a job that names its environment and passes that
environment's protection rules.

## Environments

| Environment   | Secrets                                                                        | Deployment branches | Reviewers |
| ------------- | ------------------------------------------------------------------------------ | ------------------- | --------- |
| `testing`     | `TESTING_VM_SSH_KEY` (variable: `TESTING_VM_KNOWN_HOSTS`)                      | `develop`           | optional  |
| `publish`     | `DOCKERHUB_TOKEN`                                                              | `develop`           | optional  |
| `publish-dev` | `DOCKERHUB_TOKEN`                                                              | `develop`           | none      |
| `localization`| `APP_ID`, `APP_PRIVATE_KEY`, `GH_BOT_TOKEN`, `TRANSIFEX_TOKEN`                  | `develop`           | none      |
| `pr-build`    | none (pull request image builds, which push nothing)                           | any                 | none      |

With `publish-dev` limited to `develop`, a dev image can no longer be published
by running the workflow on another branch.

## Host key

Read the host key over a trusted channel (the VM console), not from the CI
runner. Store the `known_hosts` line in `TESTING_VM_KNOWN_HOSTS`:

```sh
printf '%s %s\n' testing.openelis-global.org "$(cut -d' ' -f1,2 /etc/ssh/ssh_host_ed25519_key.pub)"
```

For a port other than 22, write the host as `[host]:port`.

## Rotation

Rotate every 90 days, and at once after a suspected exposure or when someone
with access leaves.

1. Create the new credential while the old one still works.
2. Replace the environment secret.
3. Run the workflow that uses it and confirm success.
4. Revoke the old credential.

| Secret                | Replace it at                                                   |
| --------------------- | --------------------------------------------------------------- |
| `TESTING_VM_SSH_KEY`  | new key pair; update `authorized_keys` on the VM                |
| `DOCKERHUB_TOKEN`     | Docker Hub access tokens (one per environment)                  |
| `APP_PRIVATE_KEY`     | GitHub App settings, private keys                               |
| `GH_BOT_TOKEN`        | bot account; fine-grained, this repository, pull requests and contents write |
| `TRANSIFEX_TOKEN`     | Transifex API tokens                                            |

`APP_ID` is an identifier and does not rotate.

## Branch protection for `develop`

Require a pull request with at least one approval, dismiss stale approvals,
require review from code owners for `.github/`, require the checkpoint
statuses, and block force pushes and deletion.

## Audit (quarterly)

- `python3 -m unittest discover -s .github/scripts -p 'test_workflow_security.py'`
- Compare each environment's secrets and rules with the table above.
- Confirm no secret from the table remains at repository or organization level.

## Not covered

The testing VM's `.env` and `secrets/initial-admin-password` are still files on
the host.
