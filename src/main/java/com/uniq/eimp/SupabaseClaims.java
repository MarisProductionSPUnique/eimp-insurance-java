package com.uniq.eimp;

import java.math.BigDecimal;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
class SupabaseClaims {
    private static final org.slf4j.Logger LOG = LoggerFactory.getLogger(SupabaseClaims.class);
    record PolicyOption(String policyId, String productCode) {}

    private static final String MAPPED_CUSTOMER = """
        select u.customer_id
        from eimp_user_app.eimp_accesshub_mapping m
        join eimp_user_app.eimp_user u on u.user_id=m.local_user_id
        where m.accesshub_user_id=? and m.mapping_status='ACTIVE'
          and u.account_status='ACTIVE'
        """;
    private static final String CLAIMS = """
        select c.claim_number, p.policy_number, c.claim_amount, c.description,
               c.claim_status, c.created_at
        from eimp_app.eimp_claim c join eimp_app.eimp_policy p using(policy_id)
        """;

    @Value("${eimp.claims.jdbc-url:}") private String url;
    @Value("${eimp.claims.jdbc-user:}") private String user;
    @Value("${eimp.claims.jdbc-password:}") private String password;

    boolean enabled() {
        return url != null && !url.isBlank();
    }

    List<PolicyOption> policies(long actor) {
        var sql = """
            select p.policy_number, prod.product_code
            from eimp_app.eimp_policy p
            join eimp_app.eimp_product prod using(product_id)
            join eimp_app.eimp_customer c using(customer_id)
            where p.policy_status='ACTIVE' and c.customer_status='ACTIVE'
              and p.customer_id=(%s)
            order by p.policy_number
            """.formatted(MAPPED_CUSTOMER);
        return query(sql, actor, rows -> new PolicyOption(rows.getString(1), rows.getString(2)));
    }

    List<ClaimController.Claim> claims(long actor) {
        return query(CLAIMS + " where p.customer_id=(" + MAPPED_CUSTOMER + ") order by c.created_at desc",
                actor, rows -> claim(rows, actor));
    }

    ClaimController.Claim submit(long actor, String policy, LocalDate incident, BigDecimal amount, String description) {
        // Read the inserted row in a separate statement so it is visible after the function call.
        try (var connection = DiagnosticEvents.jdbc("SUPABASE_CONNECT", () -> DriverManager.getConnection(url, user, password))) {
            connection.setAutoCommit(false);
            long id;
            try (var statement = connection.prepareStatement("select eimp_app.submit_customer_claim(?, ?, ?, ?, ?)")) {
                statement.setLong(1, actor);
                statement.setString(2, policy);
                statement.setObject(3, incident);
                statement.setBigDecimal(4, amount);
                statement.setString(5, description);
                try (var rows = DiagnosticEvents.jdbc("SQL_QUERY", statement::executeQuery)) {
                    if (!rows.next()) throw new SQLException("No claim identifier returned");
                    id = rows.getLong(1);
                }
            }
            try (var statement = connection.prepareStatement(CLAIMS + " where c.claim_id=?")) {
                statement.setLong(1, id);
                try (var rows = DiagnosticEvents.jdbc("SQL_QUERY", statement::executeQuery)) {
                    if (!rows.next()) throw new SQLException("Submitted claim unavailable");
                    var result = claim(rows, actor);
                    DiagnosticEvents.jdbc("TRANSACTION_COMMIT", () -> { connection.commit(); return null; });
                    return result;
                }
            }
        } catch (SQLException error) {
            throw failure(error);
        }
    }

    private <T> List<T> query(String sql, long actor, Row<T> map) {
        try (var connection = DiagnosticEvents.jdbc("SUPABASE_CONNECT", () -> DriverManager.getConnection(url, user, password));
             var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, actor);
            try (var rows = DiagnosticEvents.jdbc("SQL_QUERY", statement::executeQuery)) {
                var records = new ArrayList<T>();
                while (rows.next()) records.add(map.read(rows));
                return records;
            }
        } catch (SQLException error) {
            throw failure(error);
        }
    }

    private ClaimController.Claim claim(ResultSet rows, long actor) throws SQLException {
        return new ClaimController.Claim(rows.getString(1), rows.getString(2), "EIMP-AH-" + actor,
                rows.getBigDecimal(3), rows.getString(4), rows.getString(5), rows.getTimestamp(6).toInstant());
    }

    private ResponseStatusException failure(SQLException error) {
        if ("42501".equals(error.getSQLState())) return new ResponseStatusException(HttpStatus.FORBIDDEN, "Policy or customer access unavailable");
        if ("22023".equals(error.getSQLState())) return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid incident details or available coverage exceeded");
        var cause = error.getCause();
        LOG.warn("Claims database request failed: SQLState={}, cause={}", error.getSQLState(),
                cause == null ? error.getClass().getSimpleName() : cause.getClass().getSimpleName());
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Claim database unavailable");
    }

    @FunctionalInterface
    private interface Row<T> {
        T read(ResultSet rows) throws SQLException;
    }
}
