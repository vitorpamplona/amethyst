#!/usr/bin/env python3
"""
fault-proxy.py — a loopback HTTP proxy in front of a Cashu mint, for cashu-mints-headless.sh.

    fault-proxy.py UPSTREAM_URL PORT

Forwards every request to UPSTREAM_URL unchanged, except the faults it is told to inject:

    POST /__fault  {"path": "/v1/melt/bolt11", "mode": "drop", "times": 1}

injects `mode` into the next `times` requests for `path`:

    drop   forward the request, then close the connection without answering: the mint
           did the work, the wallet never hears about it (a timeout, a dropped connection)
    502    forward the request, then answer 502: a proxy giving up on a mint that answered
    429    answer 429 without forwarding: a rate limit
    404    answer 404 without forwarding: an endpoint the mint does not serve

POST /__fault/clear drops every pending fault. Stdlib only.
"""

import http.server
import json
import socket
import sys
import threading
import urllib.error
import urllib.request

UPSTREAM = sys.argv[1].rstrip("/")
PORT = int(sys.argv[2])

_lock = threading.Lock()
_faults = {}  # path -> {"mode": str, "times": int}


def take_fault(path):
    with _lock:
        fault = _faults.get(path)
        if not fault or fault["times"] <= 0:
            return None
        fault["times"] -= 1
        return fault["mode"]


class Handler(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *args):
        sys.stderr.write("fault-proxy: " + (fmt % args) + "\n")

    def _reply(self, status, body, content_type="application/json"):
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def _forward(self, method, body):
        headers = {"Accept": self.headers.get("Accept", "application/json")}
        if body is not None:
            headers["Content-Type"] = self.headers.get("Content-Type", "application/json")
        request = urllib.request.Request(UPSTREAM + self.path, data=body, method=method, headers=headers)
        try:
            with urllib.request.urlopen(request, timeout=120) as response:
                return response.status, response.read(), response.headers.get("Content-Type", "application/json")
        except urllib.error.HTTPError as error:
            return error.code, error.read(), error.headers.get("Content-Type", "application/json")

    def _handle(self, method):
        length = int(self.headers.get("Content-Length") or 0)
        body = self.rfile.read(length) if length else (b"" if method == "POST" else None)
        path = self.path.split("?", 1)[0]

        if method == "POST" and path == "/__fault/clear":
            with _lock:
                _faults.clear()
            return self._reply(200, b"{}")
        if method == "POST" and path == "/__fault":
            fault = json.loads(body or b"{}")
            with _lock:
                _faults[fault["path"]] = {"mode": fault["mode"], "times": int(fault.get("times", 1))}
            self.log_message("armed %s on %s x%s", fault["mode"], fault["path"], fault.get("times", 1))
            return self._reply(200, b"{}")

        mode = take_fault(path)
        if mode == "429":
            self.log_message("%s %s -> injected 429", method, path)
            return self._reply(429, b'{"detail":"Rate limit exceeded"}')
        if mode == "404":
            self.log_message("%s %s -> injected 404", method, path)
            return self._reply(404, b'{"detail":"Not Found"}')

        status, data, content_type = self._forward(method, body)
        if mode == "drop":
            self.log_message("%s %s -> mint answered %s, connection dropped", method, path, status)
            self.close_connection = True
            try:
                self.connection.shutdown(socket.SHUT_RDWR)
            except OSError:
                pass
            return None
        if mode == "502":
            self.log_message("%s %s -> mint answered %s, injected 502", method, path, status)
            return self._reply(502, b'{"detail":"Bad Gateway"}')
        return self._reply(status, data, content_type)

    def do_GET(self):
        self._handle("GET")

    def do_POST(self):
        self._handle("POST")


if __name__ == "__main__":
    server = http.server.ThreadingHTTPServer(("127.0.0.1", PORT), Handler)
    server.daemon_threads = True
    server.serve_forever()
