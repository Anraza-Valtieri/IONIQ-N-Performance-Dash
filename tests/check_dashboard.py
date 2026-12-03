"""Run the existing JVM dashboard checks and the WebView control check."""
from pathlib import Path
import subprocess
import tempfile

HERE = Path(__file__).resolve().parent
SOURCE = HERE.parent / "app/src"
tests = sorted(HERE.glob("*Test.java"))
with tempfile.TemporaryDirectory() as classes:
    subprocess.run(["javac", "-encoding", "UTF-8", "-sourcepath", SOURCE,
                    "-d", classes, *tests], check=True)
    for test in tests:
        subprocess.run(["java", "-cp", classes, "com.grandeur5w.performance." + test.stem],
                       check=True)
subprocess.run(["node", HERE / "check_sound_controls.cjs"], check=True)
