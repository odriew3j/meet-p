#!/usr/bin/env python3
"""Run Meet-P locally on a LAN (access point or hotspot).

- Creates a self-signed certificate (cert.pem and key.pem) if missing,
  using openssl first and the cryptography library as a fallback.
- Prints the machine's local IPs and the https://IP:8765 links.
- Starts the server over TLS so browser camera and microphone work.

Usage:
    python scripts/run_local.py           start the server
    python scripts/run_local.py --check   only create the cert and print links
"""

from __future__ import annotations

import ipaddress
import os
import socket
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CERT = ROOT / "cert.pem"
KEY = ROOT / "key.pem"
PORT = int(os.getenv("MEETP_PORT", "8765"))


def local_ips() -> list[str]:
    """Local (non-loopback) IPv4 addresses of this machine."""
    ips: set[str] = set()
    # UDP trick: reveals the outgoing interface IP without sending anything.
    for target in ("8.8.8.8", "192.168.1.1", "10.0.0.1"):
        try:
            with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as sock:
                sock.connect((target, 80))
                ips.add(sock.getsockname()[0])
        except OSError:
            pass
    try:
        for info in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET):
            ips.add(info[4][0])
    except OSError:
        pass
    result = []
    for ip in sorted(ips):
        addr = ipaddress.ip_address(ip)
        if not addr.is_loopback and not addr.is_link_local and not addr.is_unspecified:
            result.append(ip)
    return result


def make_cert_openssl(ips: list[str]) -> bool:
    san = ",".join([*(f"IP:{ip}" for ip in ips), "IP:127.0.0.1", "DNS:localhost"])
    base = [
        "openssl", "req", "-x509", "-newkey", "rsa:2048",
        "-keyout", str(KEY), "-out", str(CERT),
        "-days", "30", "-nodes", "-subj", "/CN=meetp-local",
    ]
    # Newer openssl supports -addext; retry without SAN if it fails.
    for cmd in (base + ["-addext", f"subjectAltName={san}"], base):
        try:
            proc = subprocess.run(cmd, capture_output=True, text=True)
        except FileNotFoundError:
            return False
        if proc.returncode == 0 and CERT.exists() and KEY.exists():
            return True
    return False


def make_cert_cryptography(ips: list[str]) -> bool:
    try:
        import datetime

        from cryptography import x509
        from cryptography.hazmat.primitives import hashes, serialization
        from cryptography.hazmat.primitives.asymmetric import rsa
        from cryptography.x509.oid import NameOID
    except ImportError:
        return False
    key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    name = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, "meetp-local")])
    now = datetime.datetime.now(datetime.timezone.utc)
    san = [x509.IPAddress(ipaddress.ip_address(ip)) for ip in [*ips, "127.0.0.1"]]
    san.append(x509.DNSName("localhost"))
    cert = (
        x509.CertificateBuilder()
        .subject_name(name)
        .issuer_name(name)
        .public_key(key.public_key())
        .serial_number(x509.random_serial_number())
        .not_valid_before(now - datetime.timedelta(days=1))
        .not_valid_after(now + datetime.timedelta(days=30))
        .add_extension(x509.SubjectAlternativeName(san), critical=False)
        .sign(key, hashes.SHA256())
    )
    KEY.write_bytes(
        key.private_bytes(
            serialization.Encoding.PEM,
            serialization.PrivateFormat.TraditionalOpenSSL,
            serialization.NoEncryption(),
        )
    )
    CERT.write_bytes(cert.public_bytes(serialization.Encoding.PEM))
    return True


def ensure_cert(ips: list[str]) -> bool:
    if CERT.exists() and KEY.exists():
        print("Certificate already exists: cert.pem and key.pem")
        return True
    print("Creating a self-signed certificate (cert.pem and key.pem) ...")
    if make_cert_openssl(ips) or make_cert_cryptography(ips):
        print("Certificate created.")
        return True
    print(
        "Error: neither openssl nor the cryptography library was found.\n"
        "Install one of them and run again:\n"
        "  pip install cryptography\n"
        "or install OpenSSL from https://slproweb.com/products/Win32OpenSSL.html.",
        file=sys.stderr,
    )
    return False


def print_guide(ips: list[str]) -> None:
    print()
    print("=" * 60)
    print("Meet-P local server is ready.")
    print("Everyone should join the same Wi-Fi (your access point or hotspot)")
    print("and open one of these links in their browser:")
    for ip in ips:
        print(f"    https://{ip}:{PORT}")
    print(f"    https://localhost:{PORT}   (only on this laptop)")
    if not ips:
        print("    (No local IP found; join a Wi-Fi network and run again)")
    print()
    print("The browser will show a certificate warning; click Advanced, then Proceed")
    print("so the page opens and camera and microphone work.")
    print("Announce the room code out loud so everyone joins the same room.")
    print("To stop the server: Ctrl+C")
    print("=" * 60)
    print()


def ensure_dependencies() -> bool:
    try:
        import websockets  # noqa: F401
        return True
    except ImportError:
        pass
    print("The websockets library is missing; installing from requirements.txt ...")
    proc = subprocess.run(
        [sys.executable, "-m", "pip", "install", "-r", str(ROOT / "requirements.txt")]
    )
    if proc.returncode == 0:
        return True
    # The system Python may block direct installs (PEP 668);
    # create a virtualenv, install there, and re-run with that Python.
    if os.getenv("MEETP_LOCAL_REEXEC"):
        return False
    venv_python = ROOT / ".venv" / ("Scripts/python.exe" if os.name == "nt" else "bin/python")
    if not venv_python.exists():
        print("Creating the .venv virtual environment ...")
        if subprocess.run([sys.executable, "-m", "venv", str(ROOT / ".venv")]).returncode != 0:
            return False
    proc = subprocess.run(
        [str(venv_python), "-m", "pip", "install", "-r", str(ROOT / "requirements.txt")]
    )
    if proc.returncode != 0:
        return False
    env = dict(os.environ, MEETP_LOCAL_REEXEC="1")
    os.execve(str(venv_python), [str(venv_python), str(Path(__file__).resolve()), *sys.argv[1:]], env)
    return True  # pragma: no cover - execve replaces this process


def main() -> int:
    try:
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    except (AttributeError, ValueError):
        pass
    os.chdir(ROOT)
    ips = local_ips()
    if not ensure_cert(ips):
        return 1
    print_guide(ips)
    if "--check" in sys.argv:
        print("Check finished; the server was not started (--check).")
        return 0
    if not ensure_dependencies():
        print("Error: installing dependencies failed; check your internet connection or pip.", file=sys.stderr)
        return 1
    env = dict(os.environ)
    env["MEETP_TLS_CERT"] = str(CERT)
    env["MEETP_TLS_KEY"] = str(KEY)
    env.setdefault("MEETP_HOST", "0.0.0.0")
    env["MEETP_PORT"] = str(PORT)
    try:
        proc = subprocess.run([sys.executable, "-m", "meetp.server"], env=env, cwd=ROOT)
        return proc.returncode
    except KeyboardInterrupt:
        print("\nServer stopped.")
        return 0


if __name__ == "__main__":
    raise SystemExit(main())
