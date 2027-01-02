"""FTP with and without REST, MLST and MLSD. Usage: ftp.py PORT FIRST_PASSIVE_PORT full|basic|crowded"""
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
    proto_cmds = dict(FTPHandler.proto_cmds)
    for name in {"full": (), "basic": ("REST", "MLST", "MLSD"), "crowded": ("MLST", "MLSD")}[kind]:
        del proto_cmds[name]


folder = "/srv/basic" if kind == "basic" else "/srv/storage"
Handler.authorizer.add_user("tester", "not-a-secret", folder, perm="elradfmwMT")
Handler.authorizer.add_anonymous(folder)
server = FTPServer(("0.0.0.0", port), Handler)
# Besides the one for listings, a client gets only one more connection.
server.max_cons_per_ip = 2 if kind == "crowded" else 0
server.serve_forever()
