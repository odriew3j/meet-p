#!/usr/bin/env python3
"""Run Meet-P locally on a LAN (access point or hotspot).

- Picks the active Wi-Fi/Ethernet adapter (not VMware/VPN/gateway addresses)
  and prints ONE primary https://IP:8765 link, with subnet and gateway.
- Creates a self-signed certificate covering that IP if needed.
- Checks port 8765 and the Windows Firewall rule before starting.
- Starts the server over TLS, then self-tests HTTPS on the Wi-Fi IP.

Usage:
    python scripts/run_local.py           start the server
    python scripts/run_local.py --check   diagnose only; do not start
"""

from __future__ import annotations

import ipaddress
import os
import re
import socket
import ssl
import subprocess
import sys
import time
import urllib.request
from dataclasses import dataclass, field
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CERT = ROOT / "cert.pem"
KEY = ROOT / "key.pem"
PORT = int(os.getenv("MEETP_PORT", "8765"))
FIREWALL_RULE = f"Meet-P Local {PORT}"


@dataclass(frozen=True)
class InterfaceAddress:
    interface: str
    ip: str
    netmask: str = ""
    gateway: str = ""
    ssid: str = ""

    @property
    def is_virtual(self) -> bool:
        return is_virtual_interface(self.interface)

    @property
    def is_tethering(self) -> bool:
        return is_tethering_interface(self.interface)

    @property
    def is_wifi(self) -> bool:
        name = self.interface.lower()
        return any(w in name for w in ("wi-fi", "wifi", "wlan", "wireless", "wlp"))

    @property
    def network(self) -> str:
        if not self.netmask:
            return ""
        try:
            return str(ipaddress.ip_network(f"{self.ip}/{self.netmask}", strict=False))
        except ValueError:
            return ""

    @property
    def note(self) -> str:
        notes = []
        if self.is_tethering:
            notes.append("phone tethering - only YOUR phone is on this network, "
                         "classmates cannot reach it")
        elif self.is_virtual:
            notes.append("virtual/VPN - NOT reachable from classmates' phones")
        if self.ip.endswith(".1"):
            notes.append("often the gateway/hotspot itself, not this laptop")
        return "; ".join(notes)


VIRTUAL_MARKERS = (
    "vmware", "virtualbox", "hyper-v", "vethernet", "vpn", "tailscale",
    "wireguard", "openvpn", "tap-windows", "tap adapter", "tun", "docker",
    "wsl", "zerotier", "hamachi", "nordlynx", "proton", "anyconnect",
    "fortinet", "globalprotect", "checkpoint", "sonicwall", "loopback",
    "bluetooth", "virtual adapter", "virtual ethernet", "host-only",
    "local area connection*",
)

# Phone-tethering adapters: the laptop is a client of YOUR phone only.
# Classmates are not on this network, so it can never be the primary link.
TETHERING_MARKERS = (
    "pdanet", "easytether", "tether", "remote ndis", "rndis",
    "apple mobile device", "iphone usb", "samsung mobile", "android usb",
    "mobile broadband", "wwan", "cellular",
)


def is_tethering_interface(name: str) -> bool:
    lowered = name.lower()
    return any(marker in lowered for marker in TETHERING_MARKERS)


def is_virtual_interface(name: str) -> bool:
    lowered = name.lower()
    return (any(marker in lowered for marker in VIRTUAL_MARKERS)
            or is_tethering_interface(name))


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
    """Parse Windows ipconfig: adapter, IPv4, subnet mask and gateway.

    Disconnected adapters (no IPv4) are naturally skipped.
    """
    result: list[InterfaceAddress] = []
    current = "Unknown adapter"
    pending: dict[str, str] = {}

    def flush() -> None:
        ip = pending.get("ip", "")
        if ip and _valid_ipv4(ip):
            result.append(InterfaceAddress(
                current, ip, pending.get("netmask", ""), pending.get("gateway", "")))
        pending.clear()

    for line in output.splitlines():
        if line and not line[0].isspace():
            heading = re.match(
                r"^(?:Wireless LAN adapter|Ethernet adapter|Unknown adapter|PPP adapter)\s+(.+):\s*$",
                line.strip(), re.IGNORECASE,
            )
            if heading:
                flush()
                current = heading.group(1).strip()
                continue
        m = re.search(r"IPv4 Address[^:]*:\s*([0-9.]+)", line, re.IGNORECASE)
        if m:
            pending["ip"] = m.group(1)
            continue
        m = re.search(r"Subnet Mask[^:]*:\s*([0-9.]+)", line, re.IGNORECASE)
        if m:
            pending["netmask"] = m.group(1)
            continue
        m = re.search(r"Default Gateway[^:]*:\s*([0-9.]+)", line, re.IGNORECASE)
        if m:
            pending["gateway"] = m.group(1)
    flush()
    return result


def _windows_ssid() -> str:
    try:
        proc = subprocess.run(["netsh", "wlan", "show", "interfaces"],
                              capture_output=True, text=True, timeout=10)
        for line in proc.stdout.splitlines():
            m = re.match(r"\s*SSID\s*:\s*(.+)$", line)
            if m and "BSSID" not in line:
                return m.group(1).strip()
    except (OSError, subprocess.TimeoutExpired):
        pass
    return ""


def _windows_interfaces() -> list[InterfaceAddress]:
    # ipconfig is the ground truth the user sees: adapter, IP, mask, gateway.
    try:
        proc = subprocess.run(["ipconfig"], capture_output=True, text=True, timeout=15)
        found = parse_ipconfig(proc.stdout)
    except (OSError, subprocess.TimeoutExpired):
        found = []
    if found:
        ssid = _windows_ssid()
        if ssid:
            found = [
                InterfaceAddress(i.interface, i.ip, i.netmask, i.gateway,
                                 ssid if i.is_wifi else i.ssid)
                for i in found
            ]
        return found
    return []


def _posix_interfaces() -> list[InterfaceAddress]:
    try:
        proc = subprocess.run(
            ["ip", "-o", "-4", "addr", "show", "scope", "global"],
            capture_output=True, text=True, timeout=10,
        )
        found = []
        for line in proc.stdout.splitlines():
            m = re.match(r"^\d+:\s+(\S+)\s+inet\s+([0-9.]+)/(\d+)", line)
            if m and _valid_ipv4(m.group(2)):
                prefix = int(m.group(3))
                netmask = str(ipaddress.ip_network(f"0.0.0.0/{prefix}").netmask)
                found.append(InterfaceAddress(m.group(1), m.group(2), netmask))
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
    return [InterfaceAddress("Unknown adapter", ip) for ip in sorted(ips) if _valid_ipv4(ip)]


def _rank(item: InterfaceAddress) -> tuple:
    """Active real Wi-Fi with a gateway first; virtual/gateway-like last."""
    return (
        1 if item.is_virtual else 0,
        0 if item.is_wifi else 1,
        0 if item.gateway else 1,
        1 if item.ip.endswith(".1") else 0,
        item.interface.lower(),
    )


def interface_addresses() -> list[InterfaceAddress]:
    found = _windows_interfaces() if os.name == "nt" else _posix_interfaces()
    if not found:
        found = _fallback_interfaces()
    unique: dict[str, InterfaceAddress] = {}
    for item in found:
        old = unique.get(item.ip)
        if old is None or _rank(item) < _rank(old):
            unique[item.ip] = item
    return sorted(unique.values(), key=_rank)


def primary_address(addresses: list[InterfaceAddress]) -> InterfaceAddress | None:
    """The one address classmates should use: real, non-virtual, not .1."""
    for item in addresses:
        if not item.is_virtual and not item.ip.endswith(".1"):
            return item
    # Only virtual/tethering adapters (e.g. PdaNet, VMware): classmates
    # cannot reach any of them, so there is no usable primary link.
    return None


def local_ips() -> list[str]:
    return [item.ip for item in interface_addresses()]


# ---------------------------------------------------------------- certificate

def make_cert_openssl(ips: list[str]) -> bool:
    san = ",".join([*(f"IP:{ip}" for ip in ips), "IP:127.0.0.1", "DNS:localhost"])
    base = [
        "openssl", "req", "-x509", "-newkey", "rsa:2048",
        "-keyout", str(KEY), "-out", str(CERT),
        "-days", "30", "-nodes", "-subj", "/CN=meetp-local",
    ]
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
        .subject_name(name).issuer_name(name).public_key(key.public_key())
        .serial_number(x509.random_serial_number())
        .not_valid_before(now - datetime.timedelta(days=1))
        .not_valid_after(now + datetime.timedelta(days=30))
        .add_extension(x509.SubjectAlternativeName(san), critical=False)
        .sign(key, hashes.SHA256())
    )
    KEY.write_bytes(key.private_bytes(
        serialization.Encoding.PEM,
        serialization.PrivateFormat.TraditionalOpenSSL,
        serialization.NoEncryption()))
    CERT.write_bytes(cert.public_bytes(serialization.Encoding.PEM))
    return True


def _cert_covers(ips: list[str]) -> bool:
    try:
        proc = subprocess.run(
            ["openssl", "x509", "-in", str(CERT), "-noout", "-text"],
            capture_output=True, text=True, timeout=10)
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
        print("Certificate already exists and covers the current IP.")
        return True
    if CERT.exists() and KEY.exists():
        print("Existing certificate does not cover the current IP; recreating it ...")
    print("Creating a self-signed certificate (cert.pem and key.pem) ...")
    if make_cert_openssl(ips) or make_cert_cryptography(ips):
        print("Certificate created.")
        return True
    print(
        "Error: neither openssl nor the cryptography library was found.\n"
        "Install one and run again:\n"
        "  pip install --index-url https://mirror-pypi.runflare.com/simple cryptography",
        file=sys.stderr)
    return False


# ------------------------------------------------------------------ diagnostics

def port_owner() -> str:
    """Describe who listens on PORT (Windows PID/process), or '' if free."""
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as sock:
        sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        try:
            sock.bind(("0.0.0.0", PORT))
            return ""
        except OSError:
            pass
    if os.name == "nt":
        cmd = (
            f"Get-NetTCPConnection -LocalPort {PORT} -State Listen -ErrorAction SilentlyContinue | "
            "Select-Object -First 1 | ForEach-Object { "
            "$p = Get-Process -Id $_.OwningProcess -ErrorAction SilentlyContinue; "
            "\"PID $($_.OwningProcess) ($($p.ProcessName))\" }"
        )
        try:
            proc = subprocess.run(["powershell", "-NoProfile", "-Command", cmd],
                                  capture_output=True, text=True, timeout=15)
            if proc.stdout.strip():
                return proc.stdout.strip()
        except (OSError, subprocess.TimeoutExpired):
            pass
    return "another program"


def check_port() -> bool:
    owner = port_owner()
    if not owner:
        print(f"Port {PORT}: free.")
        return True
    print(f"Port {PORT}: ALREADY IN USE by {owner}.")
    print("An older Meet-P server is probably still running (maybe without")
    print("HTTPS, which makes the https:// links fail). Stop it, then re-run:")
    print("  PowerShell:")
    print(f"    Get-NetTCPConnection -LocalPort {PORT} | Select-Object OwningProcess")
    print("    Stop-Process -Id <OwningProcess>")
    print("  Or close the old terminal window that is running the server.")
    return False


def ensure_firewall() -> None:
    """Windows: make sure inbound TCP PORT is allowed; elevate if needed."""
    if os.name != "nt":
        return
    show = ["netsh", "advfirewall", "firewall", "show", "rule", f"name={FIREWALL_RULE}"]
    try:
        proc = subprocess.run(show, capture_output=True, text=True, timeout=15)
        if proc.returncode == 0 and FIREWALL_RULE in proc.stdout:
            print(f"Windows Firewall: rule '{FIREWALL_RULE}' already exists.")
            return
    except (OSError, subprocess.TimeoutExpired):
        pass
    add_args = (
        f'advfirewall firewall add rule name="{FIREWALL_RULE}" dir=in '
        f"action=allow protocol=TCP localport={PORT} profile=any"
    )
    print(f"Windows Firewall: adding inbound rule for TCP {PORT} ...")
    try:
        proc = subprocess.run(["netsh", *add_args.split()],
                              capture_output=True, text=True, timeout=20)
        if proc.returncode == 0:
            print("Windows Firewall: rule added.")
            return
    except (OSError, subprocess.TimeoutExpired):
        pass
    # Needs admin: ask Windows for elevation (UAC prompt).
    print("Windows Firewall: administrator approval is needed; approve the UAC prompt.")
    ps = (f"Start-Process netsh -ArgumentList '{add_args}' -Verb RunAs -Wait")
    try:
        subprocess.run(["powershell", "-NoProfile", "-Command", ps], timeout=120)
        proc = subprocess.run(show, capture_output=True, text=True, timeout=15)
        if FIREWALL_RULE in proc.stdout:
            print("Windows Firewall: rule added.")
            return
    except (OSError, subprocess.TimeoutExpired):
        pass
    print("Windows Firewall: could not add the rule automatically.")
    print("Run this once in an Administrator PowerShell:")
    print(f"  netsh {add_args}")
    print("Also set the Wi-Fi network profile to Private (Settings > Network).")


def self_test(ip: str) -> bool:
    """HTTPS GET on the Wi-Fi IP exactly as a classmate's browser would."""
    url = f"https://{ip}:{PORT}/fa"
    ctx = ssl._create_unverified_context()
    deadline = time.monotonic() + 10
    while time.monotonic() < deadline:
        try:
            with urllib.request.urlopen(url, timeout=2, context=ctx) as resp:
                ok = resp.status == 200
                print(f"Self-test {url} -> HTTP {resp.status} "
                      f"({'OK' if ok else 'unexpected'})", flush=True)
                return ok
        except Exception:
            time.sleep(0.5)
    print(f"Self-test {url} -> FAILED (server did not answer on this IP)")
    return False


def print_guide(addresses: list[InterfaceAddress],
                primary: InterfaceAddress | None) -> None:
    print()
    print("=" * 72)
    if primary is None:
        print("WARNING: no usable Wi-Fi/Ethernet network for classmates.")
        if addresses:
            print("Only these adapters are active, and classmates cannot")
            print("reach any of them:")
            for item in addresses:
                suffix = f"   [{item.note}]" if item.note else ""
                print(f"    {item.interface}: {item.ip}{suffix}")
            if any(a.is_tethering for a in addresses):
                print()
                print("PdaNet/tethering is YOUR phone's private network:")
                print("only your phone and this laptop are on it, so the")
                print("class cannot join through it.")
        print()
        print("Connect this laptop to the classroom access point Wi-Fi")
        print("(the same SSID everyone else will join), then run")
        print("run-local.bat again. Or turn on Windows Mobile Hotspot")
        print("on this laptop, connect everyone to it, and re-run.")
        print("=" * 72)
        return
    print("Meet-P local server")
    print(f"  Adapter : {primary.interface}" + (f"  (SSID: {primary.ssid})" if primary.ssid else ""))
    print(f"  Laptop  : {primary.ip}" + (f"   Subnet: {primary.network}" if primary.network else ""))
    if primary.gateway:
        print(f"  Gateway : {primary.gateway}")
    print()
    print(">>> GIVE THIS LINK TO EVERYONE:")
    print(f">>>     https://{primary.ip}:{PORT}")
    print()
    print("Every phone/laptop must be on the SAME Wi-Fi (same SSID) and get")
    print(f"an IP in the same subnet ({primary.network or 'same first three numbers'}).")
    print("If a classmate's IP is in a different subnet, the access point is")
    print("separating clients; use the fallback below.")
    others = [a for a in addresses if a is not primary]
    if others:
        print()
        print("Other addresses on this laptop (do NOT give these out):")
        for item in others:
            suffix = f"   [{item.note}]" if item.note else ""
            print(f"    {item.interface}: {item.ip}{suffix}")
    print()
    print("Troubleshooting if the link does not open on a phone:")
    print("1. Same SSID on phone and laptop; turn OFF mobile data and any VPN")
    print("   on the phone (Android may route around the local network).")
    print(f"2. From another laptop on the same Wi-Fi:  ping {primary.ip}")
    print("   No reply = client isolation or different subnets on the AP.")
    print("3. Browser warning is normal: Advanced -> Proceed (self-signed).")
    print("4. Fallback that always works: turn on Windows Mobile Hotspot on")
    print("   THIS laptop (Settings > Network & internet > Mobile hotspot),")
    print("   connect everyone to it, stop this server (Ctrl+C) and re-run")
    print("   run-local.bat; give out the new link it prints.")
    print()
    print("Announce the room code out loud so everyone joins the same room.")
    print("To stop the server: Ctrl+C")
    print("=" * 72)
    print()


def ensure_dependencies() -> bool:
    try:
        import websockets  # noqa: F401
        return True
    except ImportError:
        pass
    print("The websockets library is missing; installing from requirements.txt ...")
    proc = subprocess.run(
        [sys.executable, "-m", "pip", "install", "-r", str(ROOT / "requirements.txt")])
    if proc.returncode == 0:
        return True
    if os.getenv("MEETP_LOCAL_REEXEC"):
        return False
    venv_python = ROOT / ".venv" / ("Scripts/python.exe" if os.name == "nt" else "bin/python")
    if not venv_python.exists():
        print("Creating the .venv virtual environment ...")
        if subprocess.run([sys.executable, "-m", "venv", str(ROOT / ".venv")]).returncode != 0:
            return False
    proc = subprocess.run(
        [str(venv_python), "-m", "pip", "install", "-r", str(ROOT / "requirements.txt")])
    if proc.returncode != 0:
        return False
    env = dict(os.environ, MEETP_LOCAL_REEXEC="1")
    os.execve(str(venv_python),
              [str(venv_python), str(Path(__file__).resolve()), *sys.argv[1:]], env)
    return True


def main() -> int:
    try:
        sys.stdout.reconfigure(encoding="utf-8", errors="replace", line_buffering=True)
    except (AttributeError, ValueError):
        pass
    os.chdir(ROOT)
    check_only = "--check" in sys.argv
    addresses = interface_addresses()
    primary = primary_address(addresses)
    print_guide(addresses, primary)
    if primary is None:
        return 1
    if not check_port():
        return 1
    ensure_firewall()
    if not ensure_cert([primary.ip]):
        return 1
    if check_only:
        print("Check finished; the server was not started (--check).")
        return 0
    if not ensure_dependencies():
        print("Error: installing dependencies failed.", file=sys.stderr)
        return 1
    env = dict(os.environ)
    env["MEETP_TLS_CERT"] = str(CERT)
    env["MEETP_TLS_KEY"] = str(KEY)
    env.setdefault("MEETP_HOST", "0.0.0.0")
    env["MEETP_PORT"] = str(PORT)
    proc = subprocess.Popen([sys.executable, "-m", "meetp.server"], env=env, cwd=ROOT)
    try:
        if self_test(primary.ip):
            print("Server is up. Classmates can open the link above now.")
        elif self_test("127.0.0.1"):
            print("Server itself is OK, but this laptop could not reach its own")
            print("Wi-Fi IP. On Windows this usually means the firewall rule or")
            print("the network profile (set Wi-Fi to Private); see guide above.")
        else:
            print("Server process started but the self-test failed; see errors above.")
        return proc.wait()
    except KeyboardInterrupt:
        print("\nStopping server ...")
        proc.terminate()
        try:
            proc.wait(timeout=5)
        except subprocess.TimeoutExpired:
            proc.kill()
        return 0


if __name__ == "__main__":
    raise SystemExit(main())
