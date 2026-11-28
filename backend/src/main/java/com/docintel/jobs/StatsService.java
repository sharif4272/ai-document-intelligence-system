package com.docintel.jobs;

import com.docintel.api.dto.Dtos.StatsDto;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

/** Aggregated counts for the dashboard (one cheap GROUP BY per table). */
@Service
public class StatsService {

    private final JdbcTemplate jdbc;
    private final JobQueue queue;

    public StatsService(JdbcTemplate jdbc, JobQueue queue) {
        this.jdbc = jdbc;
        this.queue = queue;
    }

    public StatsDto stats() {
        return new StatsDto(
                countBy("SELECT status, count(*) FROM documents GROUP BY status"),
                countBy("SELECT status, count(*) FROM invoices GROUP BY status"),
                queue.countByStatus("QUEUED"),
                queue.countByStatus("RUNNING"),
                queue.countByStatus("FAILED"));
    }

    private Map<String, Long> countBy(String sql) {
        Map<String, Long> result = new LinkedHashMap<>();
        jdbc.query(sql, rs -> {
            result.put(rs.getString(1), rs.getLong(2));
        });
        return result;
    }
}
