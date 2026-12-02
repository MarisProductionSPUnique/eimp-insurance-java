package com.uniq.eimp;
import java.util.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import org.springframework.beans.factory.annotation.Autowired;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/claims")
public class ClaimController {
    public record ClaimRequest(String policyId, BigDecimal amount,String description,LocalDate incidentDate) {
        public ClaimRequest(String policyId, BigDecimal amount, String description) {
            this(policyId, amount, description, null);
        }
    }
    public record Claim(String claimId,String policyId,String customerId,BigDecimal amount,String description,String status,Instant createdAt) {}
    private final Map<String,Claim> claims=new java.util.concurrent.ConcurrentHashMap<>();
    private final PolicyController policies;
    private final CustomerController customers;
    private final EmployeeController employees;
    public ClaimController(PolicyController policies,CustomerController customers,EmployeeController employees){this.policies=policies;this.customers=customers;this.employees=employees;}
    @Autowired(required = false)
    private SupabaseClaims database;

    @GetMapping("/policies")
    public List<SupabaseClaims.PolicyOption> eligiblePolicies(HttpServletRequest http) {
        if (database != null && database.enabled()) {
            return database.policies(customers.requireCustomer(http).id());
        }
        return policies.list(http).stream().filter(policy -> "ACTIVE".equals(policy.status()))
                .map(policy -> new SupabaseClaims.PolicyOption(policy.policyId(), policy.productCode())).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public synchronized Claim register(@RequestBody ClaimRequest input,HttpServletRequest http){
        var customer=customers.me(http);
        if(input.policyId()==null || input.amount()==null || input.amount().signum()<=0 || input.amount().scale()>2 || input.description()==null || input.description().isBlank() || input.description().length()>500)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid claim details");
        if (database != null && database.enabled()) {
            if (input.incidentDate() == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Incident date is required");
            }
            return database.submit(customers.requireCustomer(http).id(), input.policyId(),
                    input.incidentDate(), input.amount(), input.description());
        }
        var policy=policies.get(input.policyId(),http);
        if(!"ACTIVE".equals(policy.status()))throw new ResponseStatusException(HttpStatus.CONFLICT,"Active policy required");
        var reserved=claims.values().stream().filter(c->c.policyId().equals(policy.policyId()) && !"REJECTED".equals(c.status())).map(Claim::amount).reduce(BigDecimal.ZERO,BigDecimal::add);
        if(reserved.add(input.amount()).compareTo(BigDecimal.valueOf(policy.coverage()))>0)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Available coverage exceeded");
        if(claims.size()>=5000)throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Training capacity reached");
        var c=new Claim("CLM-"+UUID.randomUUID(),policy.policyId(),customer.customerId(),input.amount(),input.description().strip(),"SUBMITTED",Instant.now());
        claims.put(c.claimId(),c);return c;
    }
    @GetMapping
    public List<Claim> list(HttpServletRequest http){
        if (database != null && database.enabled()) return database.claims(customers.requireCustomer(http).id());
        var customer=customers.me(http);
        return claims.values().stream().filter(c->c.customerId().equals(customer.customerId())).sorted(Comparator.comparing(Claim::createdAt).reversed()).toList();
    }

    public record Action(String status,String reason) {}
    public record Event(String claimId,String status,String reason,String employee,Instant at) {}
    public record Settlement(String receiptId,String claimId,BigDecimal amount,Instant paidAt) {}
    private final List<Event> history=new ArrayList<>();
    private final Map<String,Settlement> settlements=new HashMap<>();
    @GetMapping("/employee")
    public List<Claim> employeeList(HttpServletRequest http){
        throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Dedicated claims role required");
    }
    @GetMapping("/employee/history")
    public synchronized List<Event> history(HttpServletRequest http){throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Dedicated claims role required");}
    @PostMapping("/employee/{id}")
    public synchronized Claim action(@PathVariable String id,@RequestBody Action input,HttpServletRequest http){
        throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Dedicated claims role required");
    }

    @GetMapping("/{id}/settlement")
    public synchronized Settlement receipt(@PathVariable String id,HttpServletRequest http){
        var customer=customers.me(http);var c=claims.get(id);
        if(c==null || !c.customerId().equals(customer.customerId()) || !settlements.containsKey(id))throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return settlements.get(id);
    }
public synchronized Map<String,Object> businessSummary(){var counts=new TreeMap<String,Long>();for(var c:claims.values())counts.merge(c.status(),1L,Long::sum);return Map.of("total",claims.size(),"statuses",counts,"settlements",settlements.size(),"settlementAmount",settlements.values().stream().map(Settlement::amount).reduce(BigDecimal.ZERO,BigDecimal::add));}
}
