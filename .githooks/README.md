# Git Hooks

## Pre-commit Hook

A pre-commit hook that formats and lints **staged files only** before commits to
prevent CI failures.

### Setup (Automatic)

Any Maven build of the root project (for example `mvn compile`) sets
`core.hooksPath` to `.githooks` if it is not already set. Worktrees share the
setting, and each one runs its own copy of the hooks. A `core.hooksPath` you
have set yourself is left alone, and a checkout without `.git` is skipped.

Running a plugin goal on its own, such as `mvn spotless:apply`, does not set it.
To set it without a build:

```bash
./.githooks/setup.sh
```

Or manually: `git config core.hooksPath .githooks`

`scripts/setup-workspace.sh` does this too, and installs the frontend packages
the hook formats with. Worktrees created via Cursor run it automatically
(`.cursor/worktrees.json`).

### What It Does

The hook runs on **staged files only**:

- **Java runtime**: Uses the `.sdkmanrc` Java candidate when it is installed,
  then verifies that Java 21 is active before invoking Maven.
- **Format**: Java, Markdown, Shell, XML, .gitignore, pom.xml (spotless),
  frontend (prettier). Formatted files are re-staged.

### How It Works

1. You run `git commit`
2. Hook detects file types in staging area
3. Runs appropriate formatters
4. Re-stages formatted files
5. Stops the commit if a required runtime or formatter fails; otherwise the
   commit proceeds

### Benefits

- ✅ Never forget to format
- ✅ No CI failures from formatting
- ✅ Fast (formats staged files only, not entire codebase)
- ✅ Non-intrusive (silently formats and re-stages)

### Disable Temporarily

If you need to bypass the hook:

```bash
git commit --no-verify
```

### Troubleshooting

**Hook not running?**

```bash
# Check hooks path
git config core.hooksPath

# Should show: .githooks
# If it is empty, run mvn compile or the setup command above
# If it is another path, that setting was kept; run the setup command to replace it
```

**Required runtime or formatter not found?**

- Install Maven for Spotless-managed files and Node.js/npm for frontend files
- Run `scripts/setup-workspace.sh` if `node_modules/.bin/prettier` is missing
- Install the Java version named in `.sdkmanrc`, or activate another Java 21 JDK
- A missing required tool or formatter failure stops the commit
