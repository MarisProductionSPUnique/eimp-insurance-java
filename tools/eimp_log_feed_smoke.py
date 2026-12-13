"""Exercise the real EIMP HTTP and Tomcat log feeds in a local deployment."""

import http.cookiejar
import json
import os
import re
import subprocess
import tempfile
import time
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.request import HTTPCookieProcessor, Request, build_opener

HOST = "http://127.0.0.1:18082"
KEY = "local-eimp-feed-smoke-test-key-012345"
PASSWORD = "local-eimp-support-test-password"
ENDPOINT = "/api/support/terminal-logs?server="


def main():
    env = {
        **os.environ,
        "PORT": "18082",
        "EIMP_LIVE_LOG_KEY": KEY,
        "EIMP_SUPPORT_USERNAME": "local-support-test",
        "EIMP_SUPPORT_PASSWORD": PASSWORD,
        "SERVER_SERVLET_SESSION_COOKIE_SECURE": "false",
    }
    opener = build_opener(HTTPCookieProcessor(http.cookiejar.CookieJar()))

    def request(path, *, key=None, data=None, rid=None, include_headers=False):
        headers = {"X-EIMP-Live-Log-Key": key} if key else {}
        if rid is not None:
            headers["X-Request-ID"] = rid
        if data is not None:
            headers["Content-Type"] = "application/json"
            data = json.dumps(data).encode()
        try:
            with opener.open(Request(HOST + path, data=data, headers=headers), timeout=3) as response:
                return (response.status, response.read(), response.headers) if include_headers else (response.status, response.read())
        except HTTPError as error:
            with error:
                return (error.code, error.read(), error.headers) if include_headers else (error.code, error.read())

    with tempfile.TemporaryDirectory(prefix="eimp-terminal-log-check-") as directory:
        log = Path(directory) / "eimp.log"
        with log.open("wb") as output:
            process = subprocess.Popen(
                ["java", "-jar", "target/eimp-insurance-0.0.1-SNAPSHOT.jar"],
                stdout=output, stderr=subprocess.STDOUT, env=env,
            )
            try:
                for _ in range(60):
                    try:
                        if request("/api/health")[0] == 200:
                            break
                    except URLError:
                        pass
                    time.sleep(0.25)
                else:
                    raise AssertionError("EIMP did not start")
                assert request(ENDPOINT + "web")[0] == 401
                assert request(ENDPOINT + "app", key="wrong-test-key")[0] == 401
                assert request("/api/support/login", data={
                    "username": "local-support-test", "password": PASSWORD,
                })[0] == 200
                status, _, headers = request("/api/health", rid="b" * 32, include_headers=True)
                assert status == 200 and headers["X-Request-ID"] == "b" * 32
                assert headers["X-Correlation-ID"] == "b" * 32
                status, _, headers = request("/api/health", rid="invalid id", include_headers=True)
                assert status == 200 and re.fullmatch(r"[0-9a-f-]{36}", headers["X-Request-ID"])
                status, _, headers = request("/api/simulator/java/sql", data={}, include_headers=True)
                assert status == 500
                failure_id = headers["X-Request-ID"]
                assert failure_id and headers["X-Correlation-ID"] == failure_id
                status, body = request(ENDPOINT + "web", key=KEY)
                assert status == 200
                logs = json.loads(body)["logs"]
                assert "method=GET path=/api/health status=200" in logs["access.log"]
                assert "requestId=" + failure_id in logs["access.log"]
                assert "requestId=" + failure_id in logs["error.log"]
                assert "status=500" in logs["error.log"] and "exception=SQLException" in logs["error.log"]
                status, body = request(ENDPOINT + "app", key=KEY)
                assert status == 200
                logs = json.loads(body)["logs"]
                assert "requestId=" + failure_id in logs["application.log"]
                assert any("requestId=" + "b" * 32 in line and "event=CONTROLLER_START" in line for line in logs["application.log"].splitlines())
                assert any("requestId=" + failure_id in line and "event=CONTROLLER_END" in line and "status=500" in line for line in logs["application.log"].splitlines())
                assert "status=500" in logs["application.log"]
                assert "org.apache.catalina." in logs["catalina.out"]
                assert PASSWORD not in body.decode()
            except Exception:
                print(log.read_text(encoding="utf-8", errors="replace")[-4000:])
                raise
            finally:
                process.terminate()
                try:
                    process.wait(timeout=4)
                except subprocess.TimeoutExpired:
                    process.kill()
                    process.wait()
    print("Verified unauthorized access, real EIMP request and error events, and actual Tomcat startup logs.")


if __name__ == "__main__":
    main()
