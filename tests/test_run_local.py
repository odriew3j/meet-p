import importlib.util
import sys
from pathlib import Path

spec = importlib.util.spec_from_file_location(
    "run_local", Path(__file__).parent.parent / "scripts" / "run_local.py"
)
run_local = importlib.util.module_from_spec(spec)
sys.modules["run_local"] = run_local
spec.loader.exec_module(run_local)


def test_parse_ipconfig_keeps_adapter_names():
    output = """
Windows IP Configuration

Wireless LAN adapter Wi-Fi:

   IPv4 Address. . . . . . . . . . . : 192.168.43.25
   Subnet Mask . . . . . . . . . . . : 255.255.255.0

Ethernet adapter VMware Network Adapter VMnet8:

   IPv4 Address. . . . . . . . . . . : 192.168.246.1

Unknown adapter Tailscale:

   IPv4 Address. . . . . . . . . . . : 100.100.1.2
"""
    found = run_local.parse_ipconfig(output)
    assert [(item.interface, item.ip) for item in found] == [
        ("Wi-Fi", "192.168.43.25"),
        ("VMware Network Adapter VMnet8", "192.168.246.1"),
        ("Tailscale", "100.100.1.2"),
    ]
    assert not found[0].is_virtual
    assert found[1].is_virtual
    assert found[2].is_virtual
    assert "gateway" in found[1].note


def test_virtual_interface_markers():
    for name in ("VirtualBox Host-Only", "vEthernet (WSL)", "WireGuard Tunnel"):
        assert run_local.is_virtual_interface(name)
    assert not run_local.is_virtual_interface("Wi-Fi")
