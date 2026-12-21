"""Test site server: answers byte ranges, can be slow per connection, and logs requests."""
import http.server
import os
import sys
import time

SITE, LOG = sys.argv[1], sys.argv[2]
SLOW = {"/big.mp4": 100_000}  # bytes a second for each connection


class Handler(http.server.SimpleHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def __init__(self, *args, **kwargs):
        super().__init__(*args, directory=SITE, **kwargs)

    def log_message(self, *args):
        pass

    def do_HEAD(self):
        self.answer(False)

    def do_GET(self):
        self.answer(True)

    def answer(self, body):
        path = self.path.split("?")[0]
        ranged = self.headers.get("Range")
        with open(LOG, "a") as log:
            log.write(f"{self.command} {self.path} range={ranged} "
                      f"aria={'yes' if self.headers.get('Want-Digest') else 'no'}\n")
        file = self.translate_path(path)
        if not os.path.isfile(file):
            self.send_response(404)
            self.send_header("Content-Length", "0")
            self.end_headers()
            return
        size = os.path.getsize(file)
        start, end = 0, size - 1
        if ranged and ranged.startswith("bytes="):
            a, _, b = ranged[6:].partition("-")
            start = int(a) if a else max(0, size - int(b))
            if a and b:
                end = min(int(b), size - 1)
            self.send_response(206)
            self.send_header("Content-Range", f"bytes {start}-{end}/{size}")
        else:
            self.send_response(200)
        self.send_header("Content-Type", self.guess_type(file))
        self.send_header("Content-Length", str(end - start + 1))
        self.send_header("Accept-Ranges", "bytes")
        self.end_headers()
        if not body:
            return
        rate = SLOW.get(path)
        try:
            with open(file, "rb") as source:
                source.seek(start)
                left = end - start + 1
                while left > 0:
                    piece = source.read(min(left, 30_000 if rate else 1 << 20))
                    if not piece:
                        break
                    self.wfile.write(piece)
                    left -= len(piece)
                    if rate:
                        time.sleep(len(piece) / rate)
        except (BrokenPipeError, ConnectionResetError):
            pass


Handler.extensions_map.update({".m3u8": "application/vnd.apple.mpegurl", ".ts": "video/mp2t"})
http.server.ThreadingHTTPServer(("0.0.0.0", 8000), Handler).serve_forever()
