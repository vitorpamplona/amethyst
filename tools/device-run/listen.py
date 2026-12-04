#!/usr/bin/env python3
"""
Listens on a local port and prints each connection it gets, to show whether the app dials an address.

    python3 tools/device-run/listen.py <port> <seconds>

Map the port into the emulator first (`adb -s <serial> reverse tcp:<port> tcp:<port>`), and prove the
path with a plain client from the emulator before reading silence as "the app did not dial".
A relay client's connection shows as the first bytes of an HTTP upgrade request.
"""
import socket
import sys
import time


def main():
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    port, seconds = int(sys.argv[1]), float(sys.argv[2])
    deadline = time.time() + seconds
    with socket.socket() as server:
        server.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        server.bind(("127.0.0.1", port))
        server.listen(5)
        connections = 0
        while time.time() < deadline:
            server.settimeout(max(0.1, deadline - time.time()))
            try:
                client, address = server.accept()
            except socket.timeout:
                break
            with client:
                client.settimeout(2)
                try:
                    data = client.recv(600)
                except OSError:
                    data = b""
                connections += 1
                print(time.strftime("%H:%M:%S"), "connection from", address, repr(data[:300]), flush=True)
        print(f"{connections} connection(s) in {seconds:.0f}s on port {port}")


if __name__ == "__main__":
    main()
