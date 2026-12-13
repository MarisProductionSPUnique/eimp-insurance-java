package com.uniq.eimp;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class TerminalLogFeedController {
    private static final Path APPLICATION_LOG = Path.of("/tmp/eimp-logs/application.log");
    private static final int MAX_BYTES = 128 * 1024;
    private static final int MAX_LINES = 500;
    private static final Pattern ROUTE = Pattern.compile("/[A-Za-z0-9_./{}*:\\-]{1,120}");
    private static final Pattern CLASS = Pattern.compile("[a-zA-Z_$][a-zA-Z0-9_.$]{0,119}");
    private static final String REQUEST_ID = "(?:[a-fA-F0-9]{32}|[a-fA-F0-9]{8}(?:-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12})";
    private static final Pattern SERVICE_LINE = Pattern.compile(
        "^([0-9TZ:+.\\-]{20,35}) (TRACE|DEBUG|INFO|WARN|ERROR) ([a-zA-Z0-9_.$]{1,150})(?: requestId=(none|" + REQUEST_ID + "))? - (.*)$"
    );
    private static final Pattern TOMCAT_LIFECYCLE = Pattern.compile(
        "(?:Starting|Stopping) service \\[Tomcat\\]|Starting Servlet engine: \\[Apache Tomcat/[0-9.]+\\]"
        + "|(?:Initializing|Starting|Stopping|Pausing|Destroying) ProtocolHandler \\[\"http-nio-[0-9]{1,5}\"\\]"
        + "|Tomcat (?:initialized with port|started on port) [0-9]{1,5} \\(http\\)(?: with context path '')?"
    );

    private record ServiceEvent(Instant time, String line, boolean tomcat) {}

    private final AccessLogFilter accessLog;

    public TerminalLogFeedController(AccessLogFilter accessLog) {
        this.accessLog = accessLog;
    }

    @GetMapping("/api/support/terminal-logs")
    public ResponseEntity<Map<String, Map<String, String>>> snapshot(
        @RequestHeader(value = "X-EIMP-Live-Log-Key", required = false) String key,
        @RequestParam(defaultValue = "web") String server
    ) {
        String secret = System.getenv("EIMP_LIVE_LOG_KEY");
        if (secret == null || secret.length() < 32 || key == null || key.length() > 256
                || !MessageDigest.isEqual(secret.getBytes(StandardCharsets.UTF_8), key.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        if (!server.equals("web") && !server.equals("app")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose the web or application log feed.");
        }

        List<AccessLogFilter.Entry> requests = accessLog.search("", "", 1440).stream()
            .sorted(Comparator.comparing(AccessLogFilter.Entry::timestamp)).toList();
        try {
            Map<String, String> logs = server.equals("web") ? webLogs(requests) : applicationLogs(requests);
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("logs", logs));
        } catch (IOException error) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "EIMP application log unavailable");
        }
    }

    private static Map<String, String> webLogs(List<AccessLogFilter.Entry> requests) {
        return Map.of(
            "access.log", requests.stream().map(TerminalLogFeedController::requestLine).collect(Collectors.joining()),
            "error.log", requests.stream().filter(entry -> entry.status() >= 500)
                .map(TerminalLogFeedController::requestLine).collect(Collectors.joining())
        );
    }

    private static Map<String, String> applicationLogs(List<AccessLogFilter.Entry> requests) throws IOException {
        List<ServiceEvent> events = readServiceLog(APPLICATION_LOG);
        List<ServiceEvent> tomcat = events.stream().filter(ServiceEvent::tomcat).toList();
        for (AccessLogFilter.Entry request : requests) {
            events.add(new ServiceEvent(request.timestamp(), requestLine(request), false));
        }
        events.sort(Comparator.comparing(ServiceEvent::time));
        return Map.of("application.log", latest(events), "catalina.out", latest(tomcat));
    }

    private static String requestLine(AccessLogFilter.Entry request) {
        String route = ROUTE.matcher(request.endpoint()).matches() ? request.endpoint() : "UNMATCHED";
        String reason = request.exceptionType() != null && CLASS.matcher(request.exceptionType()).matches()
            ? " exception=" + request.exceptionType() : "";
        return request.timestamp() + " " + request.level() + " requestId=" + request.correlationId()
            + " method=" + request.method() + " path=" + route + " status=" + request.status()
            + " durationMs=" + request.durationMs() + reason + "\n";
    }

    private static List<ServiceEvent> readServiceLog(Path path) throws IOException {
        ByteBuffer bytes = ByteBuffer.allocate(MAX_BYTES);
        long offset;
        try (var file = Files.newByteChannel(path, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            offset = Math.max(0, file.size() - MAX_BYTES);
            file.position(offset);
            while (bytes.hasRemaining() && file.read(bytes) > 0) {
                // Bound the snapshot even while the service is writing new events.
            }
        }
        String data = new String(bytes.array(), 0, bytes.position(), StandardCharsets.UTF_8);
        int start = offset == 0 ? 0 : data.indexOf('\n') + 1;
        int end = data.lastIndexOf('\n') + 1;
        List<ServiceEvent> events = new ArrayList<>();
        if (end > start) {
            data.substring(start, end).lines().forEach(line -> {
                ServiceEvent event = serviceEvent(line);
                if (event != null) events.add(event);
            });
        }
        return events;
    }

    private static ServiceEvent serviceEvent(String line) {
        var match = SERVICE_LINE.matcher(line);
        if (!match.matches()) return null;
        String logger = match.group(3);
        boolean tomcat = logger.startsWith("org.apache.catalina.") || logger.startsWith("org.apache.coyote.")
            || logger.startsWith("org.apache.tomcat.") || logger.endsWith(".TomcatWebServer");
        String safeLine = match.group(1) + " " + match.group(2) + " " + logger;
        if (match.group(4) != null) safeLine += " requestId=" + match.group(4);
        if ((tomcat && TOMCAT_LIFECYCLE.matcher(match.group(5)).matches())
                || (logger.equals(DiagnosticEvents.class.getName()) && match.group(4) != null
                    && !match.group(4).equals("none") && DiagnosticEvents.SAFE.matcher(match.group(5)).matches())) {
            safeLine += " - " + match.group(5);
        }
        try {
            return new ServiceEvent(Instant.parse(match.group(1)), safeLine + "\n", tomcat);
        } catch (DateTimeParseException malformed) {
            return null;
        }
    }

    private static String latest(List<ServiceEvent> events) {
        return events.stream().skip(Math.max(0, events.size() - MAX_LINES))
            .map(ServiceEvent::line).collect(Collectors.joining());
    }
}
