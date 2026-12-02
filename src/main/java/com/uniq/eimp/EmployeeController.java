package com.uniq.eimp;

import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/employees")
public class EmployeeController {
    public record Login(String username, String password) {}
    public record Employee(String username, String role) {}

    private final AccessHubClient hub;

    public EmployeeController(AccessHubClient hub) {
        this.hub = hub;
    }

    @PostMapping("/login")
    public Employee login(@RequestBody Login input, HttpServletRequest request) {
        return startSession(input, request, "UNDERWRITER");
    }

    @PostMapping("/claims/login")
    public Employee claimsLogin(@RequestBody Login input, HttpServletRequest request) {
        return startSession(input, request, "CLAIMS_OFFICER");
    }

    private Employee startSession(Login input, HttpServletRequest request, String role) {
        var identity = hub.login(input.username(), input.password(), role);
        var old = request.getSession(false);
        if (old != null) old.invalidate();

        var session = request.getSession(true);
        session.setMaxInactiveInterval(900);
        session.setAttribute("eimpEmployee", identity);
        session.setAttribute("eimpEmployeeExpiry", Instant.now().plusSeconds(3600));
        return new Employee(identity.username(), identity.role());
    }

    @GetMapping("/me")
    public Employee me(HttpServletRequest request) {
        var identity = requireRole(request, "UNDERWRITER");
        return new Employee(identity.username(), identity.role());
    }

    AccessHubClient.Identity requireRole(HttpServletRequest request, String role) {
        var session = request.getSession(false);
        if (session == null
                || !(session.getAttribute("eimpEmployee") instanceof AccessHubClient.Identity identity)
                || !(session.getAttribute("eimpEmployeeExpiry") instanceof Instant expiry)
                || !expiry.isAfter(Instant.now())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        if (!role.equals(identity.role())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Employee role required");
        }
        if (!hub.allowed(identity)) {
            session.invalidate();
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access inactive");
        }
        return identity;
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(HttpServletRequest request) {
        var session = request.getSession(false);
        if (session != null) session.invalidate();
    }
}
