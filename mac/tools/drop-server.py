"""Serves a 24 MB file and hangs up after every 9 MB of it, to test that the app's downloads carry on by themselves.
Usage: drop-server.py <port>   It prints each request's Range header."""

import sys
from http.server import BaseHTTPRequestHandler, HTTPServer

SIZE, PIECE = 24_000_000, 9_000_000


class Answer(BaseHTTPRequestHandler):
    def do_GET(self):
        asked = self.headers.get("Range")
        print("asked for", asked, flush=True)
        start = int(asked.removeprefix("bytes=").split("-")[0]) if asked else 0
        self.send_response(206 if asked else 200)
        self.send_header("Content-Length", str(SIZE - start))
        self.send_header("Accept-Ranges", "bytes")
        self.send_header("ETag", '"drop"')
        if asked:
            self.send_header("Content-Range", f"bytes {start}-{SIZE - 1}/{SIZE}")
        self.end_headers()
        self.wfile.write(bytes(min(PIECE, SIZE - start)))

    def log_message(self, *_):
        pass


HTTPServer(("127.0.0.1", int(sys.argv[1])), Answer).serve_forever()
