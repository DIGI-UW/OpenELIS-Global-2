"""Check that the analyzer harness reaches its FHIR store under a name its certificate covers."""

from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
BOOTSTRAP = ROOT / "projects" / "analyzer-harness" / "bootstrap.sh"
RESTART_HINT = "Restart oe.openelis.org and fhir.openelis.org"

COMMON = (
    "org.openelisglobal.fhirstore.uri=https://fhir.openelis.org:8443/fhir/\n"
    "org.openelisglobal.fhir.subscriber=\n"
)
HAPI = (
    "spring:\n"
    "  datasource:\n"
    "    url: 'jdbc:postgresql://db.openelis.org:5432/clinlims?currentSchema=clinlims'\n"
    "hapi:\n"
    "  fhir:\n"
    "    server_address: https://fhir.openelis.org:8443/fhir/\n"
)


class HarnessBootstrapFhirHostTest(unittest.TestCase):
    def setUp(self):
        self.root = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.root)
        properties = self.root / "volume" / "properties"
        properties.mkdir(parents=True)
        (properties / "common.properties").write_text(COMMON)
        (properties / "hapi_application.yaml").write_text(HAPI)
        self.harness = self.root / "projects" / "analyzer-harness"
        self.harness.mkdir(parents=True)
        shutil.copy2(BOOTSTRAP, self.harness / "bootstrap.sh")

    def bootstrap(self):
        result = subprocess.run(
            ["bash", str(self.harness / "bootstrap.sh"), "--local", "--skip-submodules"],
            cwd=self.root, text=True, capture_output=True, timeout=60)
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        return result.stdout

    def harness_file(self, name):
        return (self.harness / "volume" / "properties" / name).read_text()

    def test_a_new_harness_volume_names_the_fhir_store_as_its_certificate_does(self):
        output = self.bootstrap()

        self.assertIn("fhirstore.uri=https://fhir.openelis.org:8443/fhir/",
                      self.harness_file("common.properties"))
        self.assertIn("server_address: https://fhir.openelis.org:8443/fhir/",
                      self.harness_file("hapi_application.yaml"))
        self.assertNotIn(RESTART_HINT, output)

    def test_a_harness_volume_written_with_the_bare_fhir_name_is_repaired(self):
        properties = self.harness / "volume" / "properties"
        properties.mkdir(parents=True)
        (properties / "common.properties").write_text(
            COMMON.replace("fhir.openelis.org", "fhir") + "custom.key=kept\n")
        (properties / "hapi_application.yaml").write_text(
            HAPI.replace("fhir.openelis.org", "fhir").replace("db.openelis.org", "db"))

        output = self.bootstrap()

        self.assertIn(RESTART_HINT, output)
        common = self.harness_file("common.properties")
        hapi = self.harness_file("hapi_application.yaml")
        self.assertIn("fhirstore.uri=https://fhir.openelis.org:8443/fhir/", common)
        self.assertIn("custom.key=kept", common)
        self.assertIn("server_address: https://fhir.openelis.org:8443/fhir/", hapi)
        self.assertIn("jdbc:postgresql://db:5432/", hapi)
        self.assertNotIn("://fhir:", common + hapi)


if __name__ == "__main__":
    unittest.main()
