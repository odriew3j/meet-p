#!/usr/bin/env python3
"""اجرای لوکال Meet-P روی شبکهٔ محلی (اکسس‌پوینت یا هات‌اسپات).

- اگر cert.pem و key.pem نباشند، گواهی خودامضا می‌سازد
  (اول با openssl، وگرنه با کتابخانهٔ cryptography).
- IPهای محلی دستگاه و لینک‌های https://IP:8765 را چاپ می‌کند.
- سرور را با TLS اجرا می‌کند تا دوربین و میکروفون مرورگر کار کنند.

استفاده:
    python scripts/run_local.py           اجرای سرور
    python scripts/run_local.py --check   فقط ساخت گواهی و چاپ لینک‌ها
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
    """IPهای IPv4 محلی (غیر loopback) این دستگاه."""
    ips: set[str] = set()
    # روش UDP: بدون ارسال واقعی، IP رابط خروجی را می‌دهد.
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
    # opensslهای جدید -addext دارند؛ اگر نبود، بدون SAN دوباره تلاش کن.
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
        print("گواهی موجود است: cert.pem و key.pem")
        return True
    print("در حال ساخت گواهی خودامضا (cert.pem و key.pem) ...")
    if make_cert_openssl(ips) or make_cert_cryptography(ips):
        print("گواهی ساخته شد.")
        return True
    print(
        "خطا: نه openssl پیدا شد و نه کتابخانهٔ cryptography.\n"
        "یکی از این‌ها را نصب کن و دوباره اجرا کن:\n"
        "  pip install cryptography\n"
        "یا OpenSSL را از https://slproweb.com/products/Win32OpenSSL.html نصب کن.",
        file=sys.stderr,
    )
    return False


def print_guide(ips: list[str]) -> None:
    print()
    print("=" * 60)
    print("Meet-P لوکال آماده است.")
    print("بچه‌ها به همان وای‌فای (اکسس‌پوینت یا هات‌اسپات تو) وصل شوند")
    print("و یکی از این لینک‌ها را در مرورگر باز کنند:")
    for ip in ips:
        print(f"    https://{ip}:{PORT}")
    print(f"    https://localhost:{PORT}   (فقط روی همین لپ‌تاپ)")
    if not ips:
        print("    (IP محلی پیدا نشد؛ به وای‌فای وصل شو و دوباره اجرا کن)")
    print()
    print("مرورگر هشدار گواهی می‌دهد؛ روی Advanced و بعد Proceed بزنند")
    print("تا صفحه باز شود و دوربین و میکروفون کار کنند.")
    print("کد اتاق را بلند اعلام کن تا همه وارد یک اتاق شوند.")
    print("برای توقف سرور: Ctrl+C")
    print("=" * 60)
    print()


def ensure_dependencies() -> bool:
    try:
        import websockets  # noqa: F401
        return True
    except ImportError:
        pass
    print("کتابخانهٔ websockets نیست؛ در حال نصب از requirements.txt ...")
    proc = subprocess.run(
        [sys.executable, "-m", "pip", "install", "-r", str(ROOT / "requirements.txt")]
    )
    if proc.returncode == 0:
        return True
    # پایتون سیستم ممکن است نصب مستقیم را منع کند (PEP 668)؛
    # محیط مجازی بساز، آنجا نصب کن و اسکریپت را با همان پایتون ادامه بده.
    if os.getenv("MEETP_LOCAL_REEXEC"):
        return False
    venv_python = ROOT / ".venv" / ("Scripts/python.exe" if os.name == "nt" else "bin/python")
    if not venv_python.exists():
        print("در حال ساخت محیط مجازی .venv ...")
        if subprocess.run([sys.executable, "-m", "venv", str(ROOT / ".venv")]).returncode != 0:
            return False
    proc = subprocess.run(
        [str(venv_python), "-m", "pip", "install", "-r", str(ROOT / "requirements.txt")]
    )
    if proc.returncode != 0:
        return False
    env = dict(os.environ, MEETP_LOCAL_REEXEC="1")
    os.execve(str(venv_python), [str(venv_python), str(Path(__file__).resolve()), *sys.argv[1:]], env)
    return True  # pragma: no cover - execve جایگزین فرایند می‌شود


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
        print("بررسی تمام شد؛ سرور اجرا نشد (--check).")
        return 0
    if not ensure_dependencies():
        print("خطا: نصب وابستگی‌ها ناموفق بود؛ اینترنت یا pip را چک کن.", file=sys.stderr)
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
        print("\nسرور متوقف شد.")
        return 0


if __name__ == "__main__":
    raise SystemExit(main())
