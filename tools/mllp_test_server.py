#!/usr/bin/env python3
"""HL7 v2 MLLP test server. Acknowledges every message; for tests with synthetic data only.

Usage: mllp_test_server.py [--port 2575] [--bind 127.0.0.1] [--code AA|AE|AR]
                           [--tls-cert FILE --tls-key FILE]
"""
import argparse
import socketserver
import ssl
from datetime import datetime


class Handler(socketserver.BaseRequestHandler):
    def handle(self):
        if self.server.tls is None:
            self.serve()
            return
        # Handshake in the handler thread, so that a silent client does not block the others.
        self.request.settimeout(30)
        try:
            with self.server.tls.wrap_socket(self.request, server_side=True) as self.request:
                print(f"--- {datetime.now():%H:%M:%S} {self.request.version()} connection", flush=True)
                self.serve()
        except OSError as error:
            print(f"--- {datetime.now():%H:%M:%S} TLS connection failed: {error}", flush=True)

    def serve(self):
        buffer = b""
        while chunk := self.request.recv(4096):
            buffer += chunk
            while b"\x1c\r" in buffer:
                frame, buffer = buffer.split(b"\x1c\r", 1)
                self.reply(frame[frame.find(b"\x0b") + 1:].decode("utf-8", "replace"))

    def reply(self, message):
        fields = message.split("\r")[0].split("|")
        control_id = fields[9] if len(fields) > 9 else ""
        print(f"--- {datetime.now():%H:%M:%S} control ID {control_id}, answering {self.server.code}")
        print(message.replace("\r", "\n"), flush=True)
        now = f"{datetime.now():%Y%m%d%H%M%S}"
        ack = (f"MSH|^~\\&|TESTSERVER|TEST|SAP|TEST|{now}||ACK|ACK{now}|T|2.5\r"
               f"MSA|{self.server.code}|{control_id}\r")
        self.request.sendall(b"\x0b" + ack.encode() + b"\x1c\r")


class Server(socketserver.ThreadingTCPServer):
    allow_reuse_address = True
    daemon_threads = True


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--port", type=int, default=2575)
    parser.add_argument("--bind", default="127.0.0.1")
    parser.add_argument("--code", default="AA", choices=["AA", "AE", "AR"])
    parser.add_argument("--tls-cert", help="certificate (PEM); switches TLS on")
    parser.add_argument("--tls-key", help="private key (PEM) of the certificate")
    args = parser.parse_args()
    if bool(args.tls_cert) != bool(args.tls_key):
        parser.error("--tls-cert and --tls-key must be used together")
    tls = None
    if args.tls_cert:
        tls = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        tls.minimum_version = ssl.TLSVersion.TLSv1_2
        tls.load_cert_chain(args.tls_cert, args.tls_key)
    with Server((args.bind, args.port), Handler) as server:
        server.code = args.code
        server.tls = tls
        print(f"Listening on {args.bind}:{args.port} ({'TLS' if tls else 'no TLS'})", flush=True)
        try:
            server.serve_forever()
        except KeyboardInterrupt:
            pass
