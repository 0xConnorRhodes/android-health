#!/usr/bin/env python3
"""Local test double of the CouchDB backend for e2e scenarios.

Implements the exact REST surface the app uses against in-memory state:
PUT /{db} (create; 412 when it exists), GET /{db}/{id}, PUT /{db}/{id}
(409 on a rev mismatch), POST /{db} (CouchDB-minted hex id, 201), DELETE
/{db}/{id}?rev=, POST /{db}/_find (equality plus $gte/$lt range
selectors, the shape the daily-log day slice uses), and GET
/{db}/_all_docs?include_docs=true.

Auth mirrors the real contract: every route requires HTTP Basic auth
matching the seeded user and password (the app is configured with the
same values on device, so a passing run proves the app sends the
credentials the user entered). Databases are created on demand the way
the app does (ensureDb); unknown databases under a valid auth 404 the
way CouchDB does.

/__ control endpoints the scenarios drive: GET /__health, POST /__seed
{user, password, prefix, dbs: {"food-log": [...], "food-library":
[...], "metrics": [...], "app-settings": {...}}} (databases are named
<prefix><suffix> exactly as the app names them), GET /__state (every
database's docs), POST /__reset. Binds 127.0.0.1 only; the emulator
reaches it as 10.0.2.2 (the base URL the receiver writes into the
app's settings).
"""
import base64
import json
import re
import sys
import threading
import time
import uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse

PORT = 8793

LOCK = threading.Lock()
AUTH_USER = None
AUTH_PASSWORD = None
DBS = {}  # name -> {doc_id: doc}


def _db_name(prefix, suffix):
    return (prefix or "") + suffix


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *args):  # quiet; the scenarios read state, not logs
        pass

    # ---- plumbing

    def _json(self, code, body):
        raw = json.dumps(body).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(raw)))
        self.end_headers()
        self.wfile.write(raw)

    def _authorized(self):
        header = self.headers.get("Authorization", "")
        if not header.startswith("Basic "):
            return False
        try:
            decoded = base64.b64decode(header[6:]).decode()
            user, _, password = decoded.partition(":")
        except Exception:
            return False
        return AUTH_USER is not None and user == AUTH_USER and password == AUTH_PASSWORD

    def _body(self):
        length = int(self.headers.get("Content-Length", 0))
        raw = self.rfile.read(length) if length else b"{}"
        return json.loads(raw or b"{}")

    def _couch_headers(self):
        self.send_header("Content-Type", "application/json")
        self.send_header("Cache-Control", "must-revalidate")

    # ---- control endpoints (no auth; loopback only)

    def _control(self, path):
        global AUTH_USER, AUTH_PASSWORD, DBS
        if path == "/__health":
            self._json(200, {"ok": True})
            return True
        if path == "/__seed" and self.command == "POST":
            spec = self._body()
            with LOCK:
                AUTH_USER = spec["user"]
                AUTH_PASSWORD = spec["password"]
                prefix = spec.get("prefix", "")
                DBS = {}
                for suffix, docs in (spec.get("dbs") or {}).items():
                    name = _db_name(prefix, suffix)
                    DBS[name] = {}
                    if isinstance(docs, dict):
                        for doc_id, doc in docs.items():
                            d = dict(doc)
                            d["_id"] = doc_id
                            d.setdefault("_rev", "1-" + uuid.uuid4().hex[:16])
                            DBS[name][doc_id] = d
                    else:
                        for doc in docs:
                            d = dict(doc)
                            doc_id = d.setdefault("_id", uuid.uuid4().hex)
                            d.setdefault("_rev", "1-" + uuid.uuid4().hex[:16])
                            DBS[name][doc_id] = d
            self._json(200, {"ok": True})
            return True
        if path == "/__docs" and self.command == "POST":
            # Add-or-update docs in one database (create the database if
            # missing) WITHOUT replacing the rest of the state, the way a
            # backgrounded external writer lands docs mid-scenario.
            spec = self._body()
            with LOCK:
                docs = DBS.setdefault(spec["db"], {})
                for doc in spec.get("docs", []):
                    d = dict(doc)
                    doc_id = d.setdefault("_id", uuid.uuid4().hex)
                    old = docs.get(doc_id)
                    d["_rev"] = ("2-" if old else "1-") + uuid.uuid4().hex[:16]
                    docs[doc_id] = d
            self._json(200, {"ok": True})
            return True
        if path == "/__state" and self.command == "GET":
            with LOCK:
                state = {name: {"docs": list(docs.values()), "count": len(docs)}
                         for name, docs in sorted(DBS.items())}
            self._json(200, state)
            return True
        if path == "/__reset" and self.command == "POST":
            with LOCK:
                DBS = {}
            self._json(200, {"ok": True})
            return True
        return False

    # ---- CouchDB surface

    def do_GET(self):
        path = urlparse(self.path).path
        if path.startswith("/__"):
            if self._control(path):
                return
            self._json(404, {"error": "not_found"})
            return
        if not self._authorized():
            self._unauthorized()
            return
        m = re.match(r"^/([^/]+)/(_all_docs)$", path)
        if m:
            db = m.group(1)
            with LOCK:
                docs = DBS.get(db)
                if docs is None:
                    self._json(404, {"error": "not_found", "reason": "missing"})
                    return
                rows = [{"id": d["_id"], "key": d["_id"], "doc": d}
                        for d in docs.values()]
            self.send_response(200)
            self._couch_headers()
            body = json.dumps({"total_rows": len(rows), "offset": 0, "rows": rows}).encode()
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
            return
        m = re.match(r"^/([^/]+)/([^/]+)$", path)
        if m:
            db, doc_id = m.group(1), m.group(2)
            with LOCK:
                doc = DBS.get(db, {}).get(doc_id)
            if doc is None:
                self._json(404, {"error": "not_found", "reason": "missing"})
                return
            self.send_response(200)
            self._couch_headers()
            body = json.dumps(doc).encode()
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
            return
        self._json(404, {"error": "not_found"})

    def do_PUT(self):
        path = urlparse(self.path).path
        if path.startswith("/__"):
            self._json(404, {"error": "not_found"})
            return
        if not self._authorized():
            self._unauthorized()
            return
        m = re.match(r"^/([^/]+)/([^/]+)$", path)
        if not m:
            # PUT /{db} = create database (ensureDb); 412 when it exists.
            db = path.lstrip("/")
            if "/" in db or not db:
                self._json(400, {"error": "bad_request"})
                return
            with LOCK:
                existed = db in DBS
                DBS.setdefault(db, {})
            self._json(412 if existed else 201, {"ok": existed})
            return
        db, doc_id = m.group(1), m.group(2)
        doc = self._body()
        if doc_id.startswith("_design"):
            self._json(401, {"error": "unauthorized"})
            return
        with LOCK:
            docs = DBS.get(db)
            if docs is None:
                self._json(404, {"error": "not_found", "reason": "missing"})
                return
            old = docs.get(doc_id)
            want_rev = doc.get("_rev")
            if old is not None and not want_rev:
                self._json(409, {"error": "conflict", "reason": "Document update conflict."})
                return
            if want_rev and (old is None or old.get("_rev") != want_rev):
                self._json(409, {"error": "conflict", "reason": "Document update conflict."})
                return
            new_rev = ("2-" if old else "1-") + uuid.uuid4().hex[:16]
            doc["_id"] = doc_id
            doc["_rev"] = new_rev
            docs[doc_id] = doc
        self._json(201, {"ok": True, "id": doc_id, "rev": new_rev})

    def do_POST(self):
        path = urlparse(self.path).path
        if path.startswith("/__"):
            self._control(path) if self.command == "POST" else None
            return
        if not self._authorized():
            self._unauthorized()
            return
        m = re.match(r"^/([^/]+)/_find$", path)
        if m:
            db = m.group(1)
            query = self._body()
            selector = query.get("selector", {})
            limit = int(query.get("limit", 1000))
            with LOCK:
                docs = list(DBS.get(db, {}).values())
            matched = [d for d in docs if _matches(d, selector)]
            self.send_response(200)
            self._couch_headers()
            body = json.dumps({"docs": matched[:limit]}).encode()
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
            return
        m = re.match(r"^/([^/]+)$", path)
        if m:
            db = m.group(1)
            doc = self._body()
            doc.pop("_id", None)
            doc.pop("_rev", None)
            with LOCK:
                docs = DBS.setdefault(db, {})
                doc_id = uuid.uuid4().hex
                doc["_id"] = doc_id
                doc["_rev"] = "1-" + uuid.uuid4().hex[:16]
                docs[doc_id] = doc
            self._json(201, {"ok": True, "id": doc_id, "rev": doc["_rev"]})
            return
        self._json(404, {"error": "not_found"})

    def do_DELETE(self):
        path = urlparse(self.path).path
        query = urlparse(self.path).query
        if path.startswith("/__"):
            self._json(404, {"error": "not_found"})
            return
        if not self._authorized():
            self._unauthorized()
            return
        m = re.match(r"^/([^/]+)/([^/]+)$", path)
        if not m:
            self._json(400, {"error": "bad_request"})
            return
        db, doc_id = m.group(1), m.group(2)
        rev = dict(p.split("=", 1) for p in query.split("&") if "=" in p).get("rev")
        with LOCK:
            docs = DBS.get(db, {})
            old = docs.get(doc_id)
            if old is None:
                self._json(404, {"error": "not_found"})
                return
            if rev and old.get("_rev") != rev:
                self._json(409, {"error": "conflict"})
                return
            del docs[doc_id]
        self._json(200, {"ok": True, "id": doc_id, "rev": old.get("_rev")})

    def _unauthorized(self):
        self.send_response(401)
        self._couch_headers()
        self.send_header('WWW-Authenticate', 'Basic realm="couch"')
        body = b'{"error":"unauthorized"}'
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)


def _matches(doc, selector):
    """Mango subset: equality on fields, $gte/$lt/$gt/$lt comparisons,
    $or lists of selectors."""
    if "$or" in selector:
        return any(_matches(doc, sub) for sub in selector["$or"])
    for key, cond in selector.items():
        value = doc.get(key)
        if isinstance(cond, dict):
            for op, arg in cond.items():
                if op == "$gte":
                    if value is None or not _cmp(value, arg, lambda a, b: a >= b):
                        return False
                elif op == "$lt":
                    if value is None or not _cmp(value, arg, lambda a, b: a < b):
                        return False
                elif op == "$gt":
                    if value is None or not _cmp(value, arg, lambda a, b: a > b):
                        return False
                elif op == "$eq":
                    if value != arg:
                        return False
                else:
                    return False
        else:
            if value != cond:
                return False
    return True


def _cmp(a, b, op):
    try:
        return op(a, b)
    except TypeError:
        return False


if __name__ == "__main__":
    if "--port" in sys.argv:
        PORT = int(sys.argv[sys.argv.index("--port") + 1])
    server = ThreadingHTTPServer(("127.0.0.1", PORT), Handler)
    server.serve_forever()
