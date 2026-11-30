"""Small shared helpers for offline Java source probes (not a Java parser)."""
from __future__ import annotations

from pathlib import Path
import subprocess
import tempfile


def extract_java_member(source: str, signature: str) -> str:
    """Return a selected balanced-brace member from a maintained Java snippet.

    Callers select known methods whose braces are balanced in their literal text.
    This deliberately is not a full Java lexer or a Minecraft compilation check.
    """
    start = source.index(signature)
    opening = source.index("{", start)
    depth = 0
    for index in range(opening, len(source)):
        if source[index] == "{":
            depth += 1
        elif source[index] == "}":
            depth -= 1
            if depth == 0:
                return source[start:index + 1]
    raise AssertionError(f"Java member braces unmatched: {signature}")


def run_java_probe(files: dict[str, str], main: str, *, release: int = 17) -> str:
    """Compile an isolated Java fixture and run its entrypoint."""
    with tempfile.TemporaryDirectory(prefix="bcce-java-probe-") as directory:
        work = Path(directory)
        for name, body in files.items():
            target = work / name
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text(body, encoding="utf-8")
        subprocess.run(["javac", "--release", str(release), "-encoding", "UTF-8",
                        "-d", str(work), *map(str, sorted(work.rglob("*.java")))],
                       check=True, capture_output=True, text=True)
        return subprocess.check_output(["java", "-cp", str(work), main], text=True)
