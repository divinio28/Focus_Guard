#!/usr/bin/env python3
"""Runs a Gradle command again when, and only when, a download made it fail.

    python3 scripts/gradle_retry.py ./gradlew :app:lintDebug

Maven repositories sometimes answer 429 or 5xx, or time out. Those are retried twice,
after a growing pause. A compilation, test or lint failure ends the step at once.
"""

import re
import subprocess
import sys
import time

PAUSES = (30, 90)  # Seconds before the first and the second retry.

REQUEST = re.compile(r"Could not (GET|HEAD) '|Could not download |Could not get resource '")
TRANSIENT = re.compile(r"status code (429|5\d\d)\b|timed out|SocketTimeoutException")
# The wrapper downloads Gradle itself, and fails before Gradle can report anything.
WRAPPER = re.compile(
    r'^Exception in thread "main" (java\.net\.SocketTimeoutException'
    r"|java\.io\.IOException: Server returned HTTP response code: (429|5\d\d))",
    re.MULTILINE,
)
# What Gradle gives as the cause of each failure, up to its next section.
CAUSE = re.compile(r"^\* What went wrong:\n(.*?)(?=^\* |\Z)", re.MULTILINE | re.DOTALL)


def failed_on_a_download(output):
    """True if every failure Gradle reports is a download worth trying again."""
    causes = CAUSE.findall(output)
    if not causes:
        return bool(WRAPPER.search(output))
    return all(REQUEST.search(cause) and TRANSIENT.search(cause) for cause in causes)


def attempt(command):
    """Runs the command, showing its output as it comes. Returns the code and the output."""
    lines = []
    with subprocess.Popen(
        command,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        text=True,
        encoding="utf-8",
        errors="replace",
    ) as process:
        for line in process.stdout:
            print(line, end="", flush=True)
            lines.append(line)
    return process.returncode, "".join(lines)


def run(command, sleep=time.sleep):
    for pause in (*PAUSES, None):
        code, output = attempt(command)
        if code == 0 or pause is None or not failed_on_a_download(output):
            return code
        print(f"A download failed. Trying again in {pause} seconds.", flush=True)
        sleep(pause)


if __name__ == "__main__":
    if len(sys.argv) < 2:
        sys.exit("usage: gradle_retry.py COMMAND [ARGUMENT...]")
    sys.exit(run(sys.argv[1:]))
