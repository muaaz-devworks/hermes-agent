"""Android entry point for running Hermes Agent's local FastAPI server inside Chaquopy."""

from __future__ import annotations

import os
from pathlib import Path
import signal
import sys
import threading


def _configure_android_environment(data_dir: str, web_dist_dir: str) -> None:
    data_path = Path(data_dir)
    home_dir = data_path / "home"
    hermes_home = data_path / ".hermes"
    tmp_dir = data_path / "tmp"
    for directory in (data_path, home_dir, hermes_home, tmp_dir):
        directory.mkdir(parents=True, exist_ok=True)

    os.environ["HOME"] = str(home_dir)
    os.environ["HERMES_HOME"] = str(hermes_home)
    os.environ["HERMES_WEB_DIST"] = str(Path(web_dist_dir))
    os.environ["TMPDIR"] = str(tmp_dir)
    os.environ.setdefault("TERM", "dumb")
    os.environ.setdefault("HERMES_SKIP_UPDATE_CHECK", "1")

    # Android apps do not expose a standard Linux /etc/ssl/certs bundle.
    try:
        import certifi

        ca_bundle = certifi.where()
        os.environ.setdefault("SSL_CERT_FILE", ca_bundle)
        os.environ.setdefault("REQUESTS_CA_BUNDLE", ca_bundle)
    except Exception:
        pass


def _patch_non_main_thread_signals() -> None:
    """Prevent uvicorn / shutdown handlers from raising ValueError on worker threads."""
    if threading.current_thread() is threading.main_thread():
        return

    orig_signal = signal.signal

    def _safe_signal(signalnum, handler):
        if threading.current_thread() is not threading.main_thread():
            return signal.SIG_DFL
        return orig_signal(signalnum, handler)

    signal.signal = _safe_signal

    try:
        import uvicorn

        uvicorn.Server.install_signal_handlers = lambda self: None  # type: ignore[method-assign]
    except Exception:
        pass


def start_android_server(data_dir: str, web_dist_dir: str, port: int = 9119) -> None:
    """Configure environment paths and start the local Hermes web server."""
    _configure_android_environment(data_dir, web_dist_dir)
    _patch_non_main_thread_signals()

    py_root = str(Path(__file__).resolve().parent)
    if py_root not in sys.path:
        sys.path.insert(0, py_root)

    from hermes_cli.web_server import start_server

    start_server(
        host="127.0.0.1",
        port=int(port),
        open_browser=False,
        allow_public=False,
    )
