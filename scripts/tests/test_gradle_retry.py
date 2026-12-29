"""Runs gradle_retry.py on a fake command that fails the way Gradle does."""

import io
import sys
import tempfile
import unittest
from contextlib import redirect_stdout
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
import gradle_retry

# Each run prints and returns the next outcome, and counts itself.
FAKE = """
import pathlib, sys
folder = pathlib.Path(sys.argv[1])
count = folder / "count"
runs = int(count.read_text()) if count.exists() else 0
count.write_text(str(runs + 1))
outcomes = sorted(folder.glob("outcome-*"))
text = outcomes[min(runs, len(outcomes) - 1)].read_text()
print(text)
sys.exit(0 if "BUILD SUCCESSFUL" in text else 1)
"""


def failure(*causes):
    return "".join(f"* What went wrong:\n{cause}\n\n* Try:\n> Run with --info.\n" for cause in causes)


DOWNLOAD = """Execution failed for task ':app:generateReleaseUnitTestLintModel'.
> Could not resolve all files for configuration ':app:releaseUnitTestRuntimeClasspath'.
   > Could not download nativeruntime-dist-compat-1.0.20.jar
      > Could not get resource 'https://repo.maven.apache.org/maven2/a.jar'.
         > Could not GET 'https://repo.maven.apache.org/maven2/a.jar'. {}"""
TOO_MANY = DOWNLOAD.format("Received status code 429 from server: Too Many Requests")
TEST_FAILED = """Execution failed for task ':app:testDebugUnitTest'.
> There were failing tests."""
SUCCESS = "BUILD SUCCESSFUL in 1s"


class GradleRetryTest(unittest.TestCase):
    def run_fake(self, *outcomes):
        with tempfile.TemporaryDirectory() as folder:
            folder = Path(folder)
            (folder / "fake.py").write_text(FAKE)
            for number, text in enumerate(outcomes):
                (folder / f"outcome-{number}").write_text(text)
            pauses = []
            with redirect_stdout(io.StringIO()):
                code = gradle_retry.run(
                    [sys.executable, str(folder / "fake.py"), str(folder)], pauses.append
                )
            return code, int((folder / "count").read_text()), pauses

    def test_too_many_requests_then_success(self):
        self.assertEqual((0, 2, [30]), self.run_fake(failure(TOO_MANY), SUCCESS))

    def test_server_errors_and_timeouts_are_retried_twice_at_most(self):
        for reason in ("Received status code 503 from server", "Read timed out"):
            outcome = failure(DOWNLOAD.format(reason))
            self.assertEqual((1, 3, [30, 90]), self.run_fake(outcome), reason)

    def test_a_real_failure_is_not_retried(self):
        compile_error = """Execution failed for task ':app:compileDebugKotlin'.
> Compilation error. See log for more details"""
        lint_error = """Execution failed for task ':app:lintDebug'.
> Lint found errors in the project; aborting build."""
        for cause in (compile_error, TEST_FAILED, lint_error):
            self.assertEqual((1, 1, []), self.run_fake(failure(cause), SUCCESS), cause)

    def test_a_missing_dependency_is_not_retried(self):
        outcome = failure(DOWNLOAD.format("Received status code 404 from server"))
        self.assertEqual((1, 1, []), self.run_fake(outcome, SUCCESS))

    def test_a_test_that_times_out_is_not_retried(self):
        output = "SlowTest FAILED\n  java.net.SocketTimeoutException: Read timed out\n"
        self.assertEqual((1, 1, []), self.run_fake(output + failure(TEST_FAILED), SUCCESS))

    def test_a_real_failure_beside_a_download_is_not_retried(self):
        self.assertEqual((1, 1, []), self.run_fake(failure(TOO_MANY, TEST_FAILED), SUCCESS))

    def test_the_wrapper_download_is_retried(self):
        output = (
            'Exception in thread "main" java.io.IOException: '
            "Server returned HTTP response code: 502 for URL: https://services.gradle.org/g.zip"
        )
        self.assertEqual((0, 2, [30]), self.run_fake(output, SUCCESS))


if __name__ == "__main__":
    unittest.main()
