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


USER_IPCONFIG = """
Windows IP Configuration

Ethernet adapter Ethernet:

   Media State . . . . . . . . . . . : Media disconnected

Ethernet adapter VMware Network Adapter VMnet8:

   IPv4 Address. . . . . . . . . . . : 192.168.246.1
   Subnet Mask . . . . . . . . . . . : 255.255.255.0
   Default Gateway . . . . . . . . . :

Wireless LAN adapter Wi-Fi:

   IPv4 Address. . . . . . . . . . . : 192.168.2.240
   Subnet Mask . . . . . . . . . . . : 255.255.255.0
   Default Gateway . . . . . . . . . : 192.168.2.1
"""


def test_user_ipconfig_primary_is_wifi_not_vmware():
    found = run_local.parse_ipconfig(USER_IPCONFIG)
    assert [(i.interface, i.ip) for i in found] == [
        ("VMware Network Adapter VMnet8", "192.168.246.1"),
        ("Wi-Fi", "192.168.2.240"),
    ]
    ranked = sorted(found, key=run_local._rank)
    primary = run_local.primary_address(ranked)
    assert primary.interface == "Wi-Fi"
    assert primary.ip == "192.168.2.240"
    assert primary.gateway == "192.168.2.1"
    assert primary.network == "192.168.2.0/24"


PDANET_IPCONFIG = """
Windows IP Configuration

Ethernet adapter PdaNet Broadband Connection:

   IPv4 Address. . . . . . . . . . . : 10.1.19.2
   Subnet Mask . . . . . . . . . . . : 255.255.255.0
   Default Gateway . . . . . . . . . : 10.1.19.1

Ethernet adapter VMware Network Adapter VMnet8:

   IPv4 Address. . . . . . . . . . . : 192.168.246.1
   Subnet Mask . . . . . . . . . . . : 255.255.255.0

Wireless LAN adapter Wi-Fi:

   IPv4 Address. . . . . . . . . . . : 192.168.2.240
   Subnet Mask . . . . . . . . . . . : 255.255.255.0
   Default Gateway . . . . . . . . . : 192.168.2.1
"""


def test_pdanet_never_primary_when_wifi_present():
    found = run_local.parse_ipconfig(PDANET_IPCONFIG)
    pdanet = next(i for i in found if "PdaNet" in i.interface)
    assert pdanet.is_tethering and pdanet.is_virtual
    assert "tethering" in pdanet.note
    ranked = sorted(found, key=run_local._rank)
    primary = run_local.primary_address(ranked)
    assert primary.interface == "Wi-Fi"
    assert primary.ip == "192.168.2.240"


def test_only_pdanet_and_vmware_means_no_primary(capsys):
    output = PDANET_IPCONFIG.split("Wireless LAN adapter Wi-Fi:")[0]
    found = run_local.parse_ipconfig(output)
    ranked = sorted(found, key=run_local._rank)
    assert run_local.primary_address(ranked) is None
    run_local.print_guide(ranked, None)
    text = capsys.readouterr().out
    assert "WARNING" in text
    assert "PdaNet" in text
    assert "access point" in text
    assert "GIVE THIS LINK" not in text
