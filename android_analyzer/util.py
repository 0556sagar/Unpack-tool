"""Small helpers shared by the analyzers."""

_KNOWN_PUBLIC = {"1.1.1.1", "1.0.0.1", "8.8.8.8", "8.8.4.4", "9.9.9.9", "208.67.222.222"}


def plausible_ip(ip):
    """True for strings that look like a real IPv4 address rather than an OID or version number.

    Dotted numbers such as 2.5.29.14 (X.509 OIDs) or 0.15.1.1 (versions) are very common in
    binaries, so only keep addresses whose first octet is >= 11 (or a well-known resolver)
    and where every octet is 0-255.
    """
    try:
        parts = [int(p) for p in ip.split(".")]
    except ValueError:
        return False
    if len(parts) != 4 or any(p < 0 or p > 255 for p in parts):
        return False
    if ip in ("0.0.0.0", "127.0.0.1", "255.255.255.255"):
        return False
    return ip in _KNOWN_PUBLIC or parts[0] >= 11
