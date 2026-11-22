package com.elsaidi.TalebSaidi.notification.infrastructure;

import com.elsaidi.TalebSaidi.notification.api.NotificationItemView;
import com.elsaidi.TalebSaidi.notification.application.NotificationRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * JDBC persistence adapter for user notifications (REV-004, Specs pp. 20, 67-68, 105).
 */
@Repository
@RequiredArgsConstructor
public class JdbcNotificationRepository implements NotificationRepository {

    private final NamedParameterJdbcTemplate namedJdbc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    public Page<NotificationItemView> findNotifications(UUID userId, Boolean unreadOnly, Pageable pageable) {
        StringBuilder where = new StringBuilder(" WHERE user_id = :userId ");
        MapSqlParameterSource params = new MapSqlParameterSource().addValue("userId", userId);

        if (Boolean.TRUE.equals(unreadOnly)) {
            where.append(" AND read_at IS NULL ");
        }

        String countSql = "SELECT COUNT(*) FROM notifications " + where;
        Long total = namedJdbc.queryForObject(countSql, params, Long.class);
        long totalElements = total != null ? total : 0L;

        if (totalElements == 0) {
            return new PageImpl<>(Collections.emptyList(), pageable, 0);
        }

        int pageSize = pageable.getPageSize() > 0 ? pageable.getPageSize() : 20;
        long offset = pageable.getOffset();

        String selectSql = "SELECT id, user_id, type, title, body, payload, read_at, created_at "
                + "FROM notifications "
                + where
                + "ORDER BY created_at DESC "
                + "LIMIT :limit OFFSET :offset";

        params.addValue("limit", pageSize);
        params.addValue("offset", offset);

        List<NotificationItemView> content = namedJdbc.query(selectSql, params, (rs, rowNum) -> mapRow(rs));
        return new PageImpl<>(content, pageable, totalElements);
    }

    @Override
    public long countUnread(UUID userId) {
        String sql = "SELECT COUNT(*) FROM notifications WHERE user_id = :userId AND read_at IS NULL";
        MapSqlParameterSource params = new MapSqlParameterSource().addValue("userId", userId);
        Long count = namedJdbc.queryForObject(sql, params, Long.class);
        return count != null ? count : 0L;
    }

    @Override
    public boolean markAsRead(UUID userId, Long notificationId, Instant readAt) {
        String sql = "UPDATE notifications SET read_at = :readAt WHERE id = :id AND user_id = :userId AND read_at IS NULL";
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("id", notificationId)
                .addValue("userId", userId)
                .addValue("readAt", Timestamp.from(readAt != null ? readAt : Instant.now()));
        int updated = namedJdbc.update(sql, params);
        return updated > 0;
    }

    @Override
    public int markAllAsRead(UUID userId, Instant readAt) {
        String sql = "UPDATE notifications SET read_at = :readAt WHERE user_id = :userId AND read_at IS NULL";
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("userId", userId)
                .addValue("readAt", Timestamp.from(readAt != null ? readAt : Instant.now()));
        return namedJdbc.update(sql, params);
    }

    @Override
    public Optional<NotificationItemView> findByIdAndUserId(UUID userId, Long notificationId) {
        String sql = "SELECT id, user_id, type, title, body, payload, read_at, created_at "
                + "FROM notifications WHERE id = :id AND user_id = :userId";
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("id", notificationId)
                .addValue("userId", userId);
        List<NotificationItemView> list = namedJdbc.query(sql, params, (rs, rowNum) -> mapRow(rs));
        return list.stream().findFirst();
    }

    @Override
    public Long createNotification(UUID userId, String type, String title, String body, Map<String, Object> payload, Instant createdAt) {
        String sql = "INSERT INTO notifications (user_id, type, title, body, payload, created_at) "
                + "VALUES (:userId, :type, :title, :body, CAST(:payload AS jsonb), :createdAt) "
                + "RETURNING id";

        String jsonString;
        try {
            jsonString = payload != null ? objectMapper.writeValueAsString(payload) : "{}";
        } catch (Exception e) {
            jsonString = "{}";
        }

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("userId", userId)
                .addValue("type", type)
                .addValue("title", title)
                .addValue("body", body)
                .addValue("payload", jsonString)
                .addValue("createdAt", Timestamp.from(createdAt != null ? createdAt : Instant.now()));

        return namedJdbc.queryForObject(sql, params, Long.class);
    }

    private NotificationItemView mapRow(ResultSet rs) throws SQLException {
        String payloadJson = rs.getString("payload");
        Map<String, Object> payloadMap;
        if (payloadJson != null && !payloadJson.isBlank()) {
            try {
                payloadMap = objectMapper.readValue(payloadJson, new TypeReference<>() {});
            } catch (Exception e) {
                payloadMap = Collections.emptyMap();
            }
        } else {
            payloadMap = Collections.emptyMap();
        }

        Timestamp readAtTs = rs.getTimestamp("read_at");
        Timestamp createdAtTs = rs.getTimestamp("created_at");

        return new NotificationItemView(
                rs.getLong("id"),
                rs.getObject("user_id", UUID.class),
                rs.getString("type"),
                rs.getString("title"),
                rs.getString("body"),
                payloadMap,
                readAtTs != null,
                readAtTs != null ? readAtTs.toInstant() : null,
                createdAtTs != null ? createdAtTs.toInstant() : null
        );
    }
}
