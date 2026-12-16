FROM httpd:2.4-alpine
RUN set -eux; \
    apk add --no-cache ca-certificates python3; \
    sed -i -E 's/^#(LoadModule (proxy|proxy_http|ssl|socache_shmcb|headers)_module .*)/\1/;s/^Listen 80$/Listen 10000/;s/^([[:space:]]*)CustomLog .*/# disabled default log/' conf/httpd.conf; \
    printf '%s\n' \
    'ServerName localhost' \
    'ServerTokens Prod' \
    'ServerSignature Off' \
    'TraceEnable Off' \
    'ErrorLog /proc/self/fd/2' \
    'CustomLog /proc/self/fd/1 "access.log %t %m %U %>s %D"' \
    'ProxyRequests Off' \
    'SSLProxyEngine On' \
    'SSLProxyVerify require' \
    'SSLProxyVerifyDepth 5' \
    'SSLProxyCheckPeerName On' \
    'SSLProxyCACertificateFile /etc/ssl/certs/ca-certificates.crt' \
    'RequestHeader unset Forwarded' \
    'RequestHeader unset X-Forwarded-Host' \
    'RequestHeader set X-Forwarded-Proto "https"' \
    'Header always set X-EIMP-Proxy "Apache"' \
    'ProxyPass "/apache-health.txt" "!"' \
    'ProxyPass "/_terminal_logs" "http://127.0.0.1:8091/"' \
    'ProxyPass "/" "https://eimp-insurance-app.onrender.com/" connectiontimeout=10 timeout=120' \
    'ProxyPassReverse "/" "https://eimp-insurance-app.onrender.com/"' >> conf/httpd.conf; \
    echo ready > htdocs/apache-health.txt; \
    httpd -t
EXPOSE 10000

COPY <<'PY' /usr/local/bin/feed.py
import hmac, json, os, signal, subprocess, sys, threading, re
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from collections import deque

key = os.environ.pop("EIMP_APACHE_LOG_KEY").encode()
assert len(key) >= 32
logs = {name: deque(maxlen=2) for name in ("access.log", "error.log")}
lock = threading.Lock()

def capture(stream, name, output):
    for line in stream:
        output.buffer.write(line)
        output.buffer.flush()
        if b" /apache-health.txt " in line or b" /_terminal_logs " in line:
            continue
        text = line.decode("ascii","replace").encode("ascii","replace").decode()
        text = re.sub(r"[\x00-\x1f]", " ", text.strip())
        text = re.sub(r"\?\S+", "?[redacted]", text)
        text = re.sub(r"\b[A-Za-z0-9_-]{32,}\b", "[redacted]", text)
        with lock:
            pages = logs[name]
            if not pages or len(pages[-1]) >= 150:
                pages.append([])
            pages[-1].append(text[:280])

class Feed(BaseHTTPRequestHandler):
    def do_GET(self):
        if not hmac.compare_digest(self.headers.get("X-Apache-Log-Key","").encode(),key):
            return self.send_error(403)
        with lock:
            data = {name + (".1" if i else ""): "\n".join(page)
                    for name, pages in logs.items()
                    for i, page in enumerate(reversed(pages))}
            for name in logs:
                data.setdefault(name,"")
        body = json.dumps({"logs":data}).encode()
        self.send_response(200)
        self.send_header("Content-Type","application/json")
        self.send_header("Cache-Control","private, no-store")
        self.send_header("Content-Length",str(len(body)))
        self.end_headers()
        self.wfile.write(body)
    def log_message(self,*args):
        pass

server = ThreadingHTTPServer(("127.0.0.1",8091),Feed)
threading.Thread(target=server.serve_forever,daemon=True).start()
p = subprocess.Popen(["httpd-foreground"],stdout=subprocess.PIPE,stderr=subprocess.PIPE)
signal.signal(signal.SIGTERM,lambda *_: p.terminate())
for stream,name,out in [(p.stdout,"access.log",sys.stdout),(p.stderr,"error.log",sys.stderr)]:
    threading.Thread(target=capture,args=(stream,name,out),daemon=True).start()
sys.exit(p.wait())
PY
CMD ["python3","/usr/local/bin/feed.py"]
