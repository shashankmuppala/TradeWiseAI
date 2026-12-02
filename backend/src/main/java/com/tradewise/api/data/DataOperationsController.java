package com.tradewise.api.data;

import com.tradewise.common.Interval;
import com.tradewise.marketdata.MarketDataPort;
import com.tradewise.marketdata.ProviderKey;
import com.tradewise.marketdata.SessionStatus;
import com.tradewise.marketdata.adapter.angelone.AngelOneProperties;
import com.tradewise.marketdata.adapter.angelone.AngelOneSessionService;
import com.tradewise.marketdata.adapter.angelone.AngelOneSessionService.LoginDisabledException;
import com.tradewise.marketdata.ingest.BackfillService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
class DataOperationsController {

    private final List<MarketDataPort> ports;
    private final BackfillService backfill;
    private final AngelOneSessionService angelOne;
    private final AngelOneProperties angelOneProperties;
    private final JdbcClient jdbc;

    DataOperationsController(List<MarketDataPort> ports, BackfillService backfill, AngelOneSessionService angelOne,
            AngelOneProperties angelOneProperties, JdbcClient jdbc) {
        this.ports = ports;
        this.backfill = backfill;
        this.angelOne = angelOne;
        this.angelOneProperties = angelOneProperties;
        this.jdbc = jdbc;
    }

    record BackfillRequest(@NotBlank String provider, @NotNull Long instrumentId, @NotBlank String interval,
            @NotNull Instant from, @NotNull Instant to) {
    }

    record SessionRequest(String totp) {
    }

    record ProviderResponse(String provider, boolean loginEnabled, boolean sessionActive, Instant sessionExpiresAt) {
    }

    @GetMapping("/api/v1/data/providers")
    List<ProviderResponse> providers() {
        SessionStatus session = angelOne.status();
        return List.of(new ProviderResponse(ProviderKey.ANGEL_ONE.name(), angelOneProperties.allowLogin(),
                session.active(), session.expiresAt()),
                new ProviderResponse(ProviderKey.UPSTOX.name(), false, false, null),
                new ProviderResponse(ProviderKey.DHAN.name(), false, false, null));
    }

    @PostMapping("/api/v1/data/providers/{provider}/session")
    ResponseEntity<?> session(@PathVariable String provider, @RequestBody(required = false) SessionRequest request) {
        if (!ProviderKey.ANGEL_ONE.name().equals(provider)) {
            return conflict("PROVIDER_UNSUPPORTED", "Only Angel One login is implemented.");
        }
        try {
            SessionStatus status = angelOne.login(request == null ? null : request.totp());
            return ResponseEntity.ok(new ProviderResponse(provider, true, status.active(), status.expiresAt()));
        } catch (LoginDisabledException e) {
            return conflict("PROVIDER_LOGIN_DISABLED", e.getMessage());
        }
    }

    @PostMapping("/api/v1/data/backfills")
    ResponseEntity<JobResponse> backfill(@Valid @RequestBody BackfillRequest request) {
        ProviderKey provider = ProviderKey.valueOf(request.provider());
        MarketDataPort port = ports.stream().filter(candidate -> candidate.providerKey() == provider).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown provider"));
        long jobId = backfill.requestBackfill(provider, request.instrumentId(), Interval.fromCode(request.interval()),
                request.from(), request.to(), port.capabilities());
        return ResponseEntity.accepted().body(job(jobId));
    }

    @GetMapping("/api/v1/data/jobs")
    List<JobResponse> jobs() {
        return jdbc.sql("""
                SELECT id, status, provider, interval, bars_written, cursor, last_error
                FROM md.sync_job ORDER BY id DESC LIMIT 100""")
                .query((rs, n) -> new JobResponse(rs.getLong("id"), rs.getString("status"), rs.getString("provider"),
                        rs.getString("interval"), rs.getLong("bars_written"),
                        rs.getTimestamp("cursor") == null ? null : rs.getTimestamp("cursor").toInstant(),
                        rs.getString("last_error")))
                .list();
    }

    @PostMapping("/api/v1/data/jobs/{id}/resume")
    ResponseEntity<Void> resume(@PathVariable long id) {
        return backfill.resume(id) ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    @GetMapping("/api/v1/data/quality")
    List<QualityResponse> quality(@RequestParam(required = false) String severity) {
        return jdbc.sql("""
                SELECT id, instrument_id, interval, issue_type, severity, bar_time
                FROM md.data_quality_issue
                WHERE resolved_at IS NULL AND (CAST(:severity AS varchar) IS NULL OR severity = :severity)
                ORDER BY id DESC LIMIT 200""")
                .param("severity", severity)
                .query((rs, n) -> new QualityResponse(rs.getLong("id"), rs.getLong("instrument_id"),
                        rs.getString("interval"), rs.getString("issue_type"), rs.getString("severity"),
                        rs.getTimestamp("bar_time") == null ? null : rs.getTimestamp("bar_time").toInstant()))
                .list();
    }

    @PostMapping("/api/v1/data/quality/{id}/resolve")
    ResponseEntity<Void> resolve(@PathVariable long id, @RequestBody ResolveRequest request) {
        int updated = jdbc.sql("""
                UPDATE md.data_quality_issue SET resolved_at = now(), resolution = :note
                WHERE id = :id AND resolved_at IS NULL""")
                .param("id", id)
                .param("note", request.note())
                .update();
        return updated == 1 ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    private JobResponse job(long id) {
        return jobs().stream().filter(candidate -> candidate.id() == id).findFirst().orElseThrow();
    }

    private static ResponseEntity<ProblemDetail> conflict(String code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, detail);
        problem.setProperty("code", code);
        return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
    }

    record JobResponse(long id, String status, String provider, String interval, long barsWritten, Instant cursor,
            String lastError) {
    }

    record QualityResponse(long id, long instrumentId, String interval, String issueType, String severity,
            Instant barTime) {
    }

    record ResolveRequest(String note) {
    }
}
