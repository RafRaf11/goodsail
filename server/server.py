"""Serves the website and the prepared data files. The data itself comes from ingest.py, which runs in its own container."""
import email.utils, hashlib, json, mimetypes, os, re, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

DATA = os.environ.get("GOODSAIL_DATA", "/data")
STATIC = os.path.join(os.path.dirname(os.path.abspath(__file__)), "static")
FILES = {"forecast.bin": "application/octet-stream", **{n + ".json": "application/json" for n in ("forecast", "obs", "warnings", "tides")}}
mimetypes.add_type("text/javascript", ".js")
mimetypes.add_type("application/manifest+json", ".webmanifest")
CSP = ("default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; worker-src 'self' blob:; img-src 'self' data: blob: https://gis.charttools.noaa.gov "
       "https://services.arcgisonline.com; connect-src 'self' https://gis.charttools.noaa.gov https://services.arcgisonline.com; frame-ancestors 'none'; base-uri 'none'; form-action 'none'")


def version():
    """A new number whenever any page file changes, so that saved copies on the devices renew themselves."""
    h = hashlib.sha256()
    for folder, _, names in sorted(os.walk(STATIC)):
        for n in sorted(names):
            h.update(n.encode() + open(os.path.join(folder, n), "rb").read())
    return h.hexdigest()[:12]


def health():
    age = {}
    for f in FILES:
        try:
            age[f] = round((time.time() - os.path.getmtime(os.path.join(DATA, f))) / 60)
        except OSError:
            age[f] = None
    ok = all(age[f] is not None and age[f] < m for f, m in (("forecast.bin", 900), ("obs.json", 60), ("warnings.json", 60), ("tides.json", 2880)))
    return ok, age


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def do_GET(self):
        path = self.path.split("?")[0]
        if path == "/api/health":
            ok, age = health()
            return self.reply(200, json.dumps({"ok": ok, "minutes": age}).encode(), "application/json", "no-store")
        if path.startswith("/api/") and path[5:] in FILES:
            return self.file(os.path.join(DATA, path[5:]), FILES[path[5:]], "no-cache")
        if m := re.fullmatch(r"/chart/(index\.json|\d{1,2}/\d{1,5}/\d{1,5}\.webp)", path):
            return self.file(os.path.join(DATA, "chart", m[1]), "application/json" if m[1].endswith("json") else "image/webp",
                             "no-cache" if m[1].endswith("json") else "public, max-age=604800")
        if path == "/sw.js":
            return self.reply(200, SW, "text/javascript", "no-cache")
        name = "index.html" if path == "/" else path[1:]
        full = os.path.realpath(os.path.join(STATIC, name))
        if not full.startswith(STATIC + os.sep):
            return self.reply(404, b"Not found", "text/plain")
        self.file(full, mimetypes.guess_type(full)[0] or "application/octet-stream", "no-cache")

    do_HEAD = do_GET

    def file(self, path, kind, cache):
        gz = "gzip" in self.headers.get("Accept-Encoding", "") and os.path.exists(path + ".gz")
        try:
            with open(path + ".gz" if gz else path, "rb") as f:
                st, body = os.fstat(f.fileno()), f.read()
        except OSError:
            return self.reply(404, b"Not found", "text/plain")
        tag = f'W/"{st.st_mtime_ns:x}-{st.st_size:x}"'
        extra = {"ETag": tag, "Last-Modified": email.utils.formatdate(st.st_mtime, usegmt=True), "Vary": "Accept-Encoding"}
        if self.headers.get("If-None-Match") == tag:
            return self.reply(304, b"", kind, cache, extra)
        if gz:
            extra["Content-Encoding"] = "gzip"
        self.reply(200, body, kind, cache, extra)

    def reply(self, code, body, kind, cache="no-store", extra={}):
        self.send_response(code)
        text = kind.startswith("text/") or "json" in kind
        for k, v in {"Content-Type": kind + ("; charset=utf-8" if text else ""), "Cache-Control": cache, "X-Content-Type-Options": "nosniff",
                     "Referrer-Policy": "no-referrer", "Content-Security-Policy": CSP, **extra}.items():
            self.send_header(k, v)
        if code != 304:
            self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        if self.command != "HEAD" and code != 304:
            self.wfile.write(body)

    def log_message(self, *a):
        pass


if __name__ == "__main__":
    SW = open(os.path.join(STATIC, "sw.js"), "rb").read().replace(b"__VERSION__", version().encode())
    ThreadingHTTPServer(("", int(os.environ.get("PORT", 8111))), Handler).serve_forever()
