package com.uniq.eimp;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class CustomerClaimPortalTest {
    @Test
    void usesSessionIdentityAndReturnsThePersistedClaim() throws Exception {
        var customer = mock(CustomerController.class);
        var database = mock(SupabaseClaims.class);
        var controller = new ClaimController(mock(PolicyController.class), customer, mock(EmployeeController.class));
        ReflectionTestUtils.setField(controller, "database", database);
        when(customer.requireCustomer(any())).thenReturn(
                new AccessHubClient.Identity(42, "member", "Training Member", "member@example.test", "CUSTOMER"));
        when(database.enabled()).thenReturn(true);
        when(database.policies(42)).thenReturn(List.of(new SupabaseClaims.PolicyOption("POL-42", "HEALTH")));
        var incident = LocalDate.of(2026, 11, 30);
        var amount = new BigDecimal("125.00");
        var claim = new ClaimController.Claim("CLM-42", "POL-42", "EIMP-AH-42", amount, "Training claim", "SUBMITTED", Instant.EPOCH);
        when(database.submit(42, "POL-42", incident, amount, "Training claim")).thenReturn(claim);
        when(database.claims(42)).thenReturn(List.of(claim));
        when(database.submit(42, "OTHER", incident, amount, "Training claim"))
                .thenThrow(new ResponseStatusException(HttpStatus.FORBIDDEN));

        var mvc = MockMvcBuilders.standaloneSetup(controller).build();
        mvc.perform(get("/api/claims/policies")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].policyId").value("POL-42"));
        var payload = """
                {"policyId":"%s","incidentDate":"2026-11-30","amount":125.00,"description":"Training claim"}
                """;
        mvc.perform(post("/api/claims").contentType("application/json").content(payload.formatted("POL-42")))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.claimId").value("CLM-42"));
        mvc.perform(get("/api/claims")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].claimId").value("CLM-42"));
        mvc.perform(post("/api/claims").contentType("application/json").content(payload.formatted("OTHER")))
                .andExpect(status().isForbidden());
    }
}
