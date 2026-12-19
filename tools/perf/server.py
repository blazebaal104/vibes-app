import http.server
import struct
import time
import zlib


def chunk(kind, data):
    return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))


n = 512
pixels = b"".join(b"\0" + bytes([i % 256, 68, 128]) * n for i in range(n))
png = (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", n, n, 8, 2, 0, 0, 0))
       + chunk(b"IDAT", zlib.compress(pixels)) + chunk(b"IEND", b""))


class Handler(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        image = self.path.startswith("/cover.png?")
        if not image:
            time.sleep(.1)
        body = png if image else b"ok"
        self.send_response(200)
        self.send_header("Content-Type", "image/png" if image else "text/plain")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "max-age=3600" if image else "no-store")
        self.end_headers()
        self.wfile.write(body)


http.server.ThreadingHTTPServer(("127.0.0.1", 8765), Handler).serve_forever()
