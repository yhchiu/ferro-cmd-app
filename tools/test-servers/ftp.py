"""FTP with and without REST, MLST and MLSD. Usage: ftp.py PORT FIRST_PASSIVE_PORT full|basic"""
import sys

from pyftpdlib.authorizers import DummyAuthorizer
from pyftpdlib.handlers import FTPHandler
from pyftpdlib.servers import FTPServer

port, passive, kind = int(sys.argv[1]), int(sys.argv[2]), sys.argv[3]


class Handler(FTPHandler):
    authorizer = DummyAuthorizer()
    passive_ports = range(passive, passive + 30)
    # Docker passes the same ports on, so that clients which ask for PASV find them as well.
    masquerade_address = "127.0.0.1"
    if kind == "basic":
        proto_cmds = {name: about for name, about in FTPHandler.proto_cmds.items()
                      if name not in ("REST", "MLST", "MLSD")}


folder = "/srv/storage" if kind == "full" else "/srv/basic"
Handler.authorizer.add_user("tester", "not-a-secret", folder, perm="elradfmwMT")
Handler.authorizer.add_anonymous(folder)
server = FTPServer(("0.0.0.0", port), Handler)
server.max_cons_per_ip = 0
server.serve_forever()
