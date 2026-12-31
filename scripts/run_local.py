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
import re
import socket
import subprocess
import sys
from dataclasses import dataclass
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CERT = ROOT / "cert.pem"
KEY = ROOT / "key.pem"
PORT = int(os.getenv("MEETP_PORT", "8765"))


@dataclass(frozen=True)
class InterfaceAddress:
    interface: str
    ip: str

    @property
    def is_virtual(self) -> bool:
        return is_virtual_interface(self.interface)

    @property
    def note(self) -> str:
        notes = []
        if self.is_virtual:
            notes.append("virtual/VPN - usually NOT the phone Wi-Fi")
        if self.ip.endswith(".1"):
            notes.append("often the gateway/hotspot itself, not this laptop")
        return "; ".join(notes)


VIRTUAL_MARKERS = (
    "vmware", "virtualbox", "hyper-v", "vethernet", "vpn", "tailscale",
    "wireguard", "openvpn", "tap-windows", "tap adapter", "tun", "docker",
    "wsl", "zerotier", "hamachi", "nordlynx", "proton", "anyconnect",
    "fortinet", "globalprotect", "checkpoint", "sonicwall", "loopback",
    "bluetooth", "virtual adapter", "virtual ethernet", "host-only",
)


def is_virtual_interface(name: str) -> bool:
    lowered = name.lower()
    return any(marker in lowered for marker in VIRTUAL_MARKERS)


def _valid_ipv4(ip: str) -> bool:
    try:
        addr = ipaddress.ip_address(ip)
    except ValueError:
        return False
    return (
        addr.version == 4
        and not addr.is_loopback
        and not addr.is_link_local
        and not addr.is_unspecified
        and not addr.is_multicast
    )


def parse_ipconfig(output: str) -> list[InterfaceAddress]:
    """Parse Windows ipconfig output, keeping each adapter's name."""
    result: list[InterfaceAddress] = []
    current = "Unknown adapter"
    for line in output.splitlines():
        heading = re.match(
            r"^(?:Wireless LAN adapter|Ethernet adapter|Unknown adapter|PPP adapter)\s+(.+):\s*$",
            line.strip(), re.IGNORECASE,
        ) or re.match(r"^(.+):\s*$", line.strip())
        if line and not line[0].isspace() and heading:
            current = heading.group(1).strip()
            continue
        match = re.search(r"IPv4 Address[^:]*:\s*([0-9.]+)", line, re.IGNORECASE)
        if match and _valid_ipv4(match.group(1)):
            result.append(InterfaceAddress(current, match.group(1)))
    return result


def _windows_interfaces() -> list[InterfaceAddress]:
    # Get-NetIPAddress gives the real adapter alias for every IPv4 address.
    command = (
        "Get-NetIPAddress -AddressFamily IPv4 | "
        "Where-Object { $_.IPAddress -notlike '169.254.*' -and "
        "$_.IPAddress -ne '127.0.0.1' } | "
        'ForEach-Object { "$($_.InterfaceAlias)`t$($_.IPAddress)" }'
    )
    try:
        proc = subprocess.run(
            ["powershell", "-NoProfile", "-Command", command],
            capture_output=True, text=True, timeout=15,
        )
        found = []
        for line in proc.stdout.splitlines():
            if "\t" in line:
                name, ip = line.split("\t", 1)
                if _valid_ipv4(ip.strip()):
                    found.append(InterfaceAddress(name.strip(), ip.strip()))
        if found:
            return found
    except (OSError, subprocess.TimeoutExpired):
        pass
    try:
        proc = subprocess.run(["ipconfig"], capture_output=True, text=True, timeout=15)
        return parse_ipconfig(proc.stdout)
    except (OSError, subprocess.TimeoutExpired):
        return []


def _posix_interfaces() -> list[InterfaceAddress]:
    try:
        proc = subprocess.run(
            ["ip", "-o", "-4", "addr", "show", "scope", "global"],
            capture_output=True, text=True, timeout=10,
        )
        found = []
        for line in proc.stdout.splitlines():
            match = re.match(r"^\d+:\s+(\S+)\s+inet\s+([0-9.]+)/", line)
            if match and _valid_ipv4(match.group(2)):
                found.append(InterfaceAddress(match.group(1), match.group(2)))
        if found:
            return found
    except (OSError, subprocess.TimeoutExpired):
        pass
    return []


def _fallback_interfaces() -> list[InterfaceAddress]:
    ips: set[str] = set()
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
    return [InterfaceAddress("Unknown adapter", ip) for ip in sorted(ips) if _valid_ipv4(ip)]


def interface_addresses() -> list[InterfaceAddress]:
    """IPv4 addresses with adapter names, real Wi-Fi/Ethernet first."""
    found = _windows_interfaces() if os.name == "nt" else _posix_interfaces()
    if not found:
        found = _fallback_interfaces()
    unique: dict[str, InterfaceAddress] = {}
    for item in found:
        # Prefer a named real adapter if the same IP appears twice.
        old = unique.get(item.ip)
        if old is None or (old.is_virtual and not item.is_virtual):
            unique[item.ip] = item

    def rank(item: InterfaceAddress) -> tuple[int, int, str]:
        name = item.interface.lower()
        likely_lan = any(word in name for word in ("wi-fi", "wifi", "wlan", "ethernet", "en0", "wlp", "eth"))
        return (1 if item.is_virtual else 0, 0 if likely_lan else 1, item.interface.lower())

    return sorted(unique.values(), key=rank)


def local_ips() -> list[str]:
    """Local (non-loopback) IPv4 addresses of this machine."""
    return [item.ip for item in interface_addresses()]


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


def _cert_covers(ips: list[str]) -> bool:
    """True when the existing certificate lists every current IP in its SAN."""
    try:
        proc = subprocess.run(
            ["openssl", "x509", "-in", str(CERT), "-noout", "-text"],
            capture_output=True, text=True, timeout=10,
        )
        if proc.returncode == 0:
            return all(ip in proc.stdout for ip in ips)
    except (OSError, subprocess.TimeoutExpired):
        pass
    try:
        from cryptography import x509

        cert = x509.load_pem_x509_certificate(CERT.read_bytes())
        san = cert.extensions.get_extension_for_class(x509.SubjectAlternativeName).value
        covered = {str(ip) for ip in san.get_values_for_type(x509.IPAddress)}
        return set(ips) <= covered
    except Exception:
        return False


def ensure_cert(ips: list[str]) -> bool:
    if CERT.exists() and KEY.exists() and _cert_covers(ips):
        print("Certificate already exists: cert.pem and key.pem")
        return True
    if CERT.exists() and KEY.exists():
        print("Existing certificate does not cover the current IP addresses; recreating it ...")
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


def print_guide(addresses: list[InterfaceAddress]) -> None:
    print()
    print("=" * 72)
    print("Meet-P local server is ready.")
    print("The server listens on 0.0.0.0 (all network interfaces).")
    print()
    print("Pick the link for the SAME network the phone is connected to.")
    print("The adapter name is shown first; virtual/VPN adapters are listed last")
    print("and are usually not reachable from the phone.")
    print()
    for item in addresses:
        suffix = f"   [{item.note}]" if item.note else ""
        print(f"    {item.interface}: https://{item.ip}:{PORT}{suffix}")
    print(f"    This laptop only: https://localhost:{PORT}")
    if not addresses:
        print("    (No local IP found; join a Wi-Fi network and run again)")
    print()
    print("How to choose:")
    print("- Access point: use the laptop IP on that access point's Wi-Fi/Ethernet.")
    print("- Phone hotspot: the phone is the gateway (often the .1 address).")
    print("  Use the LAPTOP's IP on the hotspot network, not the phone/gateway .1.")
    print("- Do not use VMware, VirtualBox, Hyper-V, VPN or Tailscale addresses")
    print("  unless the phone is deliberately on that same virtual network.")
    print("- If none of the links opens, compare with `ipconfig` on Windows and")
    print("  check the phone and laptop really share one Wi-Fi/hotspot network.")
    print()
    print("The browser will show a certificate warning; click Advanced, then Proceed")
    print("so the page opens and camera and microphone work.")
    print("Announce the room code out loud so everyone joins the same room.")
    print("To stop the server: Ctrl+C")
    print("=" * 72)
    print()


def port_is_free() -> bool:
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as sock:
        try:
            sock.bind(("0.0.0.0", PORT))
        except OSError:
            return False
    return True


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
    addresses = interface_addresses()
    ips = [item.ip for item in addresses]
    if not ensure_cert(ips):
        return 1
    print_guide(addresses)
    if "--check" not in sys.argv and not port_is_free():
        print(
            f"Error: port {PORT} is already in use. An older Meet-P server is "
            "probably still running (possibly without HTTPS, which would make "
            "the https:// links fail). Stop it first, then run this again.\n"
            "Windows PowerShell:\n"
            f"  Get-NetTCPConnection -LocalPort {PORT} | Select-Object OwningProcess\n"
            "  Stop-Process -Id <OwningProcess>",
            file=sys.stderr,
        )
        return 1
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
