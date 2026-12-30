import importlib.util
import io
import os
from pathlib import Path
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout

_spec = importlib.util.spec_from_file_location(
    "backend_layer_coverage", Path(__file__).with_name("backend_layer_coverage.py")
)
coverage = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(coverage)

JACOCO_HEADER = (
    "GROUP,PACKAGE,CLASS,INSTRUCTION_MISSED,INSTRUCTION_COVERED,"
    "BRANCH_MISSED,BRANCH_COVERED,LINE_MISSED,LINE_COVERED,"
    "COMPLEXITY_MISSED,COMPLEXITY_COVERED,METHOD_MISSED,METHOD_COVERED"
)


def write_jacoco_csv(path: Path, rows: list[tuple[str, str, int, int]]) -> Path:
    path.parent.mkdir(parents=True, exist_ok=True)
    lines = [JACOCO_HEADER]
    for package, cls, missed, covered in rows:
        lines.append(f"openelisglobal,{package},{cls},{missed},{covered},0,0,0,0,0,0,0,0")
    path.write_text("\n".join(lines) + "\n", encoding="utf-8")
    return path


class BackendLayerCoverageTest(unittest.TestCase):
    def setUp(self):
        self.tempdir = tempfile.TemporaryDirectory()
        self.root = Path(self.tempdir.name)

    def tearDown(self):
        self.tempdir.cleanup()

    def run_cli(self, *args: str) -> tuple[int, str, str]:
        stdout, stderr = io.StringIO(), io.StringIO()
        with redirect_stdout(stdout), redirect_stderr(stderr):
            code = coverage.main(list(args))
        return code, stdout.getvalue(), stderr.getvalue()

    def test_classify_layer_matches_package_segments_without_substring_false_positives(self):
        self.assertEqual(coverage.classify_layer("org.openelisglobal.sample.controller"), "controller")
        self.assertEqual(coverage.classify_layer("org.openelisglobal.sample.controller.rest"), "controller")
        self.assertEqual(coverage.classify_layer("org.openelisglobal.sample.service"), "service")
        self.assertEqual(coverage.classify_layer("org.openelisglobal.common.services"), "service")
        self.assertEqual(coverage.classify_layer("org.openelisglobal.common.services.historyservices"), "service")
        self.assertEqual(coverage.classify_layer("org.openelisglobal.sample.dao"), "dao")
        self.assertEqual(coverage.classify_layer("org.openelisglobal.sample.daoimpl"), "dao")
        self.assertEqual(coverage.classify_layer("org.openelisglobal.sample.valueholder"), "valueholder")
        self.assertEqual(coverage.classify_layer("org.openelisglobal.sample.form"), "form")
        self.assertEqual(coverage.classify_layer("org.openelisglobal.typeofsample.formbean"), "form")
        # Non-layer packages containing substrings must map to other
        self.assertEqual(coverage.classify_layer("org.openelisglobal.common.formfields"), "other")
        self.assertEqual(coverage.classify_layer("org.openelisglobal.metricservice.action"), "other")
        self.assertEqual(coverage.classify_layer("org.openelisglobal.common.util"), "other")

    def test_reports_instruction_coverage_for_all_layers_and_markdown_summary(self):
        csv_path = write_jacoco_csv(
            self.root / "custom.csv",
            [
                ("org.openelisglobal.sample.controller.rest", "SampleRestController", 20, 80),
                ("org.openelisglobal.sample.service", "SampleServiceImpl", 10, 90),
                ("org.openelisglobal.sample.daoimpl", "SampleDAOImpl", 25, 75),
                ("org.openelisglobal.sample.valueholder", "Sample", 50, 50),
                ("org.openelisglobal.sample.form", "SampleForm", 60, 40),
                ("org.openelisglobal.common.util", "StringUtil", 15, 85),
            ],
        )
        summary_path = self.root / "summary.md"

        code, out, err = self.run_cli("--csv", str(csv_path), "--summary", str(summary_path))

        self.assertEqual(code, 0, err)
        self.assertEqual(err, "")
        self.assertIn("instruction coverage", out.lower())
        self.assertIn("controller   :  80.00% (covered=80, total=100)", out)
        self.assertIn("service      :  90.00% (covered=90, total=100)", out)
        self.assertIn("dao          :  75.00% (covered=75, total=100)", out)
        self.assertIn("valueholder  :  50.00% (covered=50, total=100)", out)
        self.assertIn("form         :  40.00% (covered=40, total=100)", out)
        self.assertIn("other        :  85.00% (covered=85, total=100)", out)
        self.assertIn("all          :  70.00% (covered=420, total=600)", out)

        summary = summary_path.read_text(encoding="utf-8")
        self.assertIn("## Backend layer instruction coverage", summary)
        self.assertIn("| service | 90.00% | 90 | 100 |", summary)
        self.assertIn("| all | 70.00% | 420 | 600 |", summary)

    def test_supports_default_csv_path_without_arguments(self):
        default_csv = write_jacoco_csv(
            self.root / "target/site/jacoco/jacoco.csv",
            [
                ("org.openelisglobal.sample.controller", "SampleController", 1, 9),
            ],
        )
        previous_cwd = os.getcwd()
        try:
            os.chdir(self.root)
            code, out, err = self.run_cli()
        finally:
            os.chdir(previous_cwd)

        self.assertTrue(default_csv.is_file())
        self.assertEqual(code, 0, err)
        self.assertIn("instruction coverage", out.lower())
        self.assertIn("controller   :  90.00% (covered=9, total=10)", out)
        self.assertIn("all          :  90.00% (covered=9, total=10)", out)

    def test_supports_positional_csv_argument_and_zero_instruction_layers(self):
        csv_path = write_jacoco_csv(
            self.root / "partial.csv",
            [
                ("org.openelisglobal.patient.service", "PatientServiceImpl", 2, 8),
            ],
        )

        code, out, err = self.run_cli(str(csv_path))

        self.assertEqual(code, 0, err)
        self.assertIn("service      :  80.00% (covered=8, total=10)", out)
        self.assertIn("controller   :   0.00% (covered=0, total=0)", out)
        self.assertIn("all          :  80.00% (covered=8, total=10)", out)

    def test_missing_and_empty_and_malformed_csvs_fail_with_nonzero_exit(self):
        missing = self.root / "does-not-exist.csv"
        code, _, err = self.run_cli(str(missing))
        self.assertEqual(code, 2)
        self.assertIn("JaCoCo CSV not found", err)

        empty_csv = write_jacoco_csv(self.root / "empty.csv", [])
        code, _, err = self.run_cli(str(empty_csv))
        self.assertEqual(code, 3)
        self.assertIn("0 instructions found", err)

        bad_header = self.root / "bad_header.csv"
        bad_header.write_text("PACKAGE,LINE_MISSED\norg.example,1\n", encoding="utf-8")
        code, _, err = self.run_cli(str(bad_header))
        self.assertEqual(code, 2)
        self.assertIn("missing required columns", err)

        code, _, err = self.run_cli("--csv", str(empty_csv), str(empty_csv))
        self.assertEqual(code, 2)
        self.assertIn("not both", err)

    def test_optional_threshold_gating_passes_and_fails(self):
        csv_path = write_jacoco_csv(
            self.root / "gated.csv",
            [
                ("org.openelisglobal.sample.service", "SampleServiceImpl", 10, 90),
                ("org.openelisglobal.sample.dao", "SampleDAO", 50, 50),
            ],
        )

        ok_code, _, ok_err = self.run_cli(
            "--csv", str(csv_path), "--min-overall", "70", "--min-layer", "service=85", "--min-layer", "dao=50"
        )
        self.assertEqual(ok_code, 0, ok_err)

        fail_code, _, fail_err = self.run_cli(
            "--csv", str(csv_path), "--min-overall", "75", "--min-layer", "dao=60"
        )
        self.assertEqual(fail_code, 1)
        self.assertIn("all instruction coverage 70.00% is below minimum 75.00%", fail_err)
        self.assertIn("dao instruction coverage 50.00% is below minimum 60.00%", fail_err)


if __name__ == "__main__":
    unittest.main()
