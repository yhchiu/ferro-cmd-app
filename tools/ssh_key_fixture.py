"""Isolated Linux test VM only. Run a command against two read-only loopback OpenSSH fixtures.

Requires root, a root-owned working directory with secure ancestors, /run/sshd,
the nobody account, and Python cryptography. Only disposable test keys are served.
In a container, FIXTURE_ADDRESS=0.0.0.0 lets the ports be published.
"""
import os
from pathlib import Path
import secrets
import socket
import socketserver
import struct
import subprocess
import sys
import tempfile
import threading
import time

from cryptography.hazmat.primitives import serialization as ser
from cryptography.hazmat.primitives.asymmetric import ec, ed25519, rsa

ADDRESS = os.environ.get("FIXTURE_ADDRESS", "localhost")


def public(key):
    return key.public_key().public_bytes(ser.Encoding.OpenSSH, ser.PublicFormat.OpenSSH)


def cases(keys):
    formats = ser.PrivateFormat
    for key in keys:
        kinds = [formats.OpenSSH, formats.PKCS8]
        if not isinstance(key, ed25519.Ed25519PrivateKey):
            kinds.append(formats.TraditionalOpenSSL)
        for kind in kinds:
            for password in [b"", ("測試" + secrets.token_hex(16)).encode()]:
                enc = ser.BestAvailableEncryption(password) if password else ser.NoEncryption()
                data = key.private_bytes(ser.Encoding.PEM, kind, enc)
                yield struct.pack(">II", len(data), len(password)) + data + password
    ec_pem = keys[1].private_bytes(ser.Encoding.PEM, formats.TraditionalOpenSSL, ser.NoEncryption())
    minimal = subprocess.check_output(["openssl", "ec", "-no_public"], input=ec_pem, stderr=subprocess.DEVNULL)
    yield struct.pack(">II", len(minimal), 0) + minimal
    wrong = ed25519.Ed25519PrivateKey.generate().private_bytes(
        ser.Encoding.PEM, formats.OpenSSH, ser.NoEncryption())
    yield struct.pack(">II", len(wrong), 0) + wrong


def start_server(port, host, jail, auth):
    fd = os.memfd_create("fixture")
    os.fchmod(fd, 0o600)
    os.write(fd, host.private_bytes(ser.Encoding.PEM, ser.PrivateFormat.OpenSSH, ser.NoEncryption()))
    config = f"""
ListenAddress {ADDRESS}
AddressFamily inet
Port {port}
PidFile none
HostKey /proc/{os.getpid()}/fd/{fd}
AuthorizedKeysFile none
AuthorizedKeysCommand /usr/bin/cat {auth}
AuthorizedKeysCommandUser nobody
AllowUsers nobody
PermitRootLogin no
AuthenticationMethods publickey
PasswordAuthentication no
KbdInteractiveAuthentication no
UsePAM yes
DisableForwarding yes
PermitTTY no
ChrootDirectory {jail}
Subsystem sftp internal-sftp
ForceCommand internal-sftp -R
LogLevel QUIET
"""
    proc = subprocess.Popen(["/usr/sbin/sshd", "-D", "-e", "-f", "/dev/stdin"],
                            stdin=subprocess.PIPE, text=True)
    proc.stdin.write(config)
    proc.stdin.close()
    return proc


def main(command):
    if not command or os.geteuid() or not Path("/run/sshd").is_dir():
        raise SystemExit("Requires a command and an isolated Linux test VM with sshd")
    keys = [rsa.generate_private_key(public_exponent=65537, key_size=2048),
            ec.generate_private_key(ec.SECP256R1()), ed25519.Ed25519PrivateKey.generate()]
    payload = b"".join(cases(keys))

    class Loopback(socketserver.TCPServer):
        allow_reuse_address = True

    class Fixture(socketserver.BaseRequestHandler):
        def handle(self):
            self.request.sendall(payload)

    with tempfile.TemporaryDirectory(dir=Path.cwd()) as jail, tempfile.TemporaryDirectory() as auth:
        os.chmod(jail, 0o755)
        os.chmod(auth, 0o755)
        path = Path(auth) / "authorized_keys"
        path.write_bytes(b"\n".join(b"restrict " + public(k) for k in keys) + b"\n")
        path.chmod(0o644)
        (Path(jail) / "Example.txt").write_text("Ferro Commander")
        servers = []
        try:
            for port, host in [(2622, ec.generate_private_key(ec.SECP256R1())),
                               (2623, ed25519.Ed25519PrivateKey.generate())]:
                servers.append(start_server(port, host, jail, path))
                for _ in range(50):
                    if servers[-1].poll() is not None:
                        raise SystemExit("OpenSSH fixture failed to start")
                    try:
                        with socket.create_connection(("localhost", port), timeout=1):
                            break
                    except OSError:
                        time.sleep(0.1)
                else:
                    raise SystemExit("OpenSSH fixture timeout")
            with Loopback((ADDRESS, 2624), Fixture) as fixture:
                threading.Thread(target=fixture.serve_forever, daemon=True).start()
                try:
                    return subprocess.call(command)
                finally:
                    fixture.shutdown()
        finally:
            for server in servers:
                server.terminate()
                server.wait(timeout=10)


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
