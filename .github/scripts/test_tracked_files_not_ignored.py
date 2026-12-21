"""A tracked file must not match the repository's ignore rules.

Git keeps tracking a file that a later rule ignores, but tools that stage by
path refuse it, and the rule hides whether the file is still meant to be here.
"""

import subprocess
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


class TrackedFilesAreNotIgnored(unittest.TestCase):
    def test_no_tracked_file_matches_an_ignore_rule(self):
        # Only the repository's own .gitignore files count, so a developer's
        # personal ignore list cannot change the result.
        listed = subprocess.run(
            ["git", "ls-files", "--cached", "--ignored", "--exclude-per-directory=.gitignore"],
            cwd=ROOT,
            check=True,
            capture_output=True,
            text=True,
        ).stdout.splitlines()

        self.assertEqual(
            [],
            listed,
            "These tracked files match a rule in .gitignore. Either the rule is too broad "
            "(narrow it or add an exception) or the file should not be tracked (git rm --cached).",
        )


if __name__ == "__main__":
    unittest.main()
