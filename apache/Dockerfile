FROM httpd:2.4-alpine
RUN set -eux; \
    apk add --no-cache ca-certificates; \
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
    'ProxyPass "/" "https://eimp-insurance-app.onrender.com/" connectiontimeout=10 timeout=120' \
    'ProxyPassReverse "/" "https://eimp-insurance-app.onrender.com/"' >> conf/httpd.conf; \
    echo ready > htdocs/apache-health.txt; \
    httpd -t
EXPOSE 10000
