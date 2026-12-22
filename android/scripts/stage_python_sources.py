#!/usr/bin/env python3
"""Stage Hermes Agent Python modules and built web UI into the Android project."""

from __future__ import annotations

from pathlib import Path
import shutil

ROOT = Path(__file__).resolve().parents[2]
ANDROID_PY = ROOT / "android" / "app" / "src" / "main" / "python"
ANDROID_ASSETS_WEB = ROOT / "android" / "app" / "src" / "main" / "assets" / "web_dist"

PYTHON_PACKAGES = [
    "acp_adapter",
    "agent",
    "cron",
    "gateway",
    "hermes_agent",
    "hermes_cli",
    "hermes_platform",
    "pm",
    "plugins",
    "providers",
    "tools",
    "tui_gateway",
]

IGNORE_NAMES = {
    "__pycache__",
    ".pytest_cache",
    ".mypy_cache",
    ".ruff_cache",
    "web_dist",
    "node_modules",
    "tests",
}


def _ignore(_dir: str, names: list[str]) -> set[str]:
    return {n for n in names if n in IGNORE_NAMES or n.endswith(".pyc")}


def main() -> None:
    ANDROID_PY.mkdir(parents=True, exist_ok=True)

    # Copy top-level Python files from repo root (excluding setup/test/scratch scripts).
    for py_file in ROOT.glob("*.py"):
        if py_file.name in {"setup.py", "batch_runner.py"} or py_file.name.startswith("test_"):
            continue
        shutil.copy2(py_file, ANDROID_PY / py_file.name)

    # Copy core Python packages.
    for pkg in PYTHON_PACKAGES:
        src = ROOT / pkg
        dst = ANDROID_PY / pkg
        if not src.is_dir():
            continue
        if dst.exists():
            shutil.rmtree(dst)
        shutil.copytree(src, dst, ignore=_ignore)

    # update_channel imports these modules during Android startup.
    for module in ("pm/environments.py", "pm/paths.py"):
        if not (ANDROID_PY / module).is_file():
            raise FileNotFoundError(f"Missing Android startup dependency: {module}")

    # Stage built web dashboard into Android assets/web_dist.
    web_dist = ROOT / "hermes_cli" / "web_dist"
    if not (web_dist / "index.html").is_file():
        raise FileNotFoundError(
            f"Built web UI not found at {web_dist}; run `pnpm --dir web run build` first."
        )
    if ANDROID_ASSETS_WEB.exists():
        shutil.rmtree(ANDROID_ASSETS_WEB)
    shutil.copytree(web_dist, ANDROID_ASSETS_WEB)
    print(f"Staged Python modules into {ANDROID_PY} and web UI into {ANDROID_ASSETS_WEB}")


if __name__ == "__main__":
    main()
