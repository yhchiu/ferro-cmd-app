"""Gives the public test password to device tests: one byte with its length, then the password."""
import socketserver


class Handler(socketserver.BaseRequestHandler):
    def handle(self):
        self.request.sendall(b"\x0cnot-a-secret")


socketserver.ThreadingTCPServer.allow_reuse_address = True
socketserver.ThreadingTCPServer(("0.0.0.0", 2625), Handler).serve_forever()
