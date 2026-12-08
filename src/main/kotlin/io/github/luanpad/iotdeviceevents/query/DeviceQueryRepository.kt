package io.github.luanpad.iotdeviceevents.query

import io.github.luanpad.iotdeviceevents.domain.ConnectivityInfo
import io.github.luanpad.iotdeviceevents.domain.GeoPoint
import io.github.luanpad.iotdeviceevents.domain.HealthIssue
import io.github.luanpad.iotdeviceevents.domain.HealthStatus
import io.github.luanpad.iotdeviceevents.domain.SafetyCategory
import io.github.luanpad.iotdeviceevents.domain.SdCardInfo
import io.github.luanpad.iotdeviceevents.domain.Severity
import io.github.luanpad.iotdeviceevents.persistence.getDoubleOrNull
import io.github.luanpad.iotdeviceevents.persistence.getEnum
import io.github.luanpad.iotdeviceevents.persistence.getEnumOrNull
import io.github.luanpad.iotdeviceevents.persistence.getInstant
import io.github.luanpad.iotdeviceevents.persistence.getInstantOrNull
import io.github.luanpad.iotdeviceevents.persistence.getIntOrNull
import io.github.luanpad.iotdeviceevents.persistence.getStringList
import io.github.luanpad.iotdeviceevents.persistence.getUuid
import io.github.luanpad.iotdeviceevents.persistence.toTimestamptz
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.Instant
import kotlin.jvm.optionals.getOrNull

/**
 * Lado de leitura: SQL explícito com JdbcClient, sem ORM. As consultas por câmera usam o
 * índice `(device_id, occurred_at)` e as da frota partem da tabela `device`, que já
 * aponta para o relatório de saúde mais recente de cada câmera.
 */
@Repository
class DeviceQueryRepository(private val jdbc: JdbcClient) {

    fun findDevice(deviceId: String, onlineSince: Instant): DeviceHealthView? =
        jdbc.sql(
            """
            SELECT d.device_id, d.vehicle_id, d.first_seen_at, d.last_seen_at,
                   d.last_seen_at >= :onlineSince AS online,
                   $HEALTH_COLUMNS
              FROM device d
              LEFT JOIN health_report h ON h.event_id = d.current_health_report_id
             WHERE d.device_id = :deviceId
            """.trimIndent(),
        )
            .param("deviceId", deviceId)
            .param("onlineSince", onlineSince.toTimestamptz())
            .query { rs, _ ->
                DeviceHealthView(
                    deviceId = rs.getString("device_id"),
                    vehicleId = rs.getString("vehicle_id"),
                    connection = rs.connectionStatus("online"),
                    firstSeenAt = rs.getInstant("first_seen_at"),
                    lastSeenAt = rs.getInstant("last_seen_at"),
                    currentHealth = rs.getObject("event_id")?.let { rs.toHealthReport() },
                )
            }
            .optional()
            .getOrNull()

    fun existsDevice(deviceId: String): Boolean =
        jdbc.sql("SELECT EXISTS (SELECT 1 FROM device WHERE device_id = :deviceId)")
            .param("deviceId", deviceId)
            .query(Boolean::class.javaObjectType)
            .single()

    fun findHealthHistory(
        deviceId: String,
        window: TimeWindow,
        status: HealthStatus?,
        page: PageRequest,
    ): PageView<HealthReportView> {
        val where = SqlWhere()
            .and("h.device_id = :deviceId", "deviceId" to deviceId)
            .and("h.occurred_at >= :from AND h.occurred_at < :to", *window.params())
        if (status != null) where.and("h.status = :status", "status" to status.name)

        val total = count("SELECT COUNT(*) FROM health_report h WHERE $where", where.params)
        val items = jdbc.sql(
            """
            SELECT $HEALTH_COLUMNS
              FROM health_report h
             WHERE $where
             ORDER BY h.occurred_at DESC, h.event_id
             LIMIT :limit OFFSET :offset
            """.trimIndent(),
        )
            .params(where.params + page.params())
            .query { rs, _ -> rs.toHealthReport() }
            .list()
        return PageView(items, page.page, page.size, total, window)
    }

    fun findSafetyEvents(
        deviceId: String,
        window: TimeWindow,
        category: SafetyCategory?,
        minSeverity: Severity?,
        page: PageRequest,
    ): PageView<SafetyEventView> {
        val where = SqlWhere()
            .and("s.device_id = :deviceId", "deviceId" to deviceId)
            .and("s.occurred_at >= :from AND s.occurred_at < :to", *window.params())
        if (category != null) where.and("s.category = :category", "category" to category.name)
        if (minSeverity != null) where.and("s.severity IN (:severities)", "severities" to severitiesFrom(minSeverity))

        val total = count("SELECT COUNT(*) FROM safety_event s WHERE $where", where.params)
        val items = jdbc.sql(
            """
            SELECT s.event_id, s.vehicle_id, s.category, s.severity, s.speed_kmh,
                   s.latitude, s.longitude, s.video_clip_id, s.occurred_at, s.received_at
              FROM safety_event s
             WHERE $where
             ORDER BY s.occurred_at DESC, s.event_id
             LIMIT :limit OFFSET :offset
            """.trimIndent(),
        )
            .params(where.params + page.params())
            .query { rs, _ -> rs.toSafetyEvent() }
            .list()
        return PageView(items, page.page, page.size, total, window)
    }

    fun fleetSummary(onlineSince: Instant): FleetHealthSummary {
        val byStatus = jdbc.sql(
            """
            SELECT h.status,
                   COUNT(*)                                               AS devices,
                   COUNT(*) FILTER (WHERE d.last_seen_at >= :onlineSince) AS online
              FROM device d
              LEFT JOIN health_report h ON h.event_id = d.current_health_report_id
             GROUP BY h.status
            """.trimIndent(),
        )
            .param("onlineSince", onlineSince.toTimestamptz())
            .query { rs, _ -> StatusRow(rs.getEnumOrNull<HealthStatus>("status"), rs.getLong("devices"), rs.getLong("online")) }
            .list()
            .associateBy { it.status }

        // Cada problema ativo vira uma linha (unnest do array) para contar câmeras por problema.
        val issues = jdbc.sql(
            """
            SELECT i.issue, COUNT(*) AS devices
              FROM device d
              JOIN health_report h ON h.event_id = d.current_health_report_id
             CROSS JOIN LATERAL unnest(h.issues) AS i(issue)
             GROUP BY i.issue
             ORDER BY devices DESC, i.issue
            """.trimIndent(),
        )
            .query { rs, _ -> IssueCount(rs.getEnum("issue"), rs.getLong("devices")) }
            .list()

        val total = byStatus.values.sumOf { it.devices }
        val online = byStatus.values.sumOf { it.online }
        fun devicesWith(status: HealthStatus?) = byStatus[status]?.devices ?: 0
        return FleetHealthSummary(
            totalDevices = total,
            online = online,
            offline = total - online,
            byStatus = StatusCounts(
                healthy = devicesWith(HealthStatus.HEALTHY),
                degraded = devicesWith(HealthStatus.DEGRADED),
                critical = devicesWith(HealthStatus.CRITICAL),
                unknown = devicesWith(null),
            ),
            issues = issues,
        )
    }

    /** Câmeras que pedem atenção primeiro: CRITICAL, DEGRADED, HEALTHY e, por fim, sem relatório. */
    fun findFleetDevices(
        status: HealthStatus?,
        connection: ConnectionStatus?,
        onlineSince: Instant,
        page: PageRequest,
    ): PageView<FleetDeviceView> {
        val where = SqlWhere()
        if (status != null) where.and("h.status = :status", "status" to status.name)
        when (connection) {
            ConnectionStatus.ONLINE -> where.and("d.last_seen_at >= :onlineSince")
            ConnectionStatus.OFFLINE -> where.and("d.last_seen_at < :onlineSince")
            null -> Unit
        }
        val params = where.params + ("onlineSince" to onlineSince.toTimestamptz())
        val from = "FROM device d LEFT JOIN health_report h ON h.event_id = d.current_health_report_id"

        val total = count("SELECT COUNT(*) $from WHERE $where", params)
        val items = jdbc.sql(
            """
            SELECT d.device_id, d.vehicle_id, d.last_seen_at,
                   d.last_seen_at >= :onlineSince AS online,
                   h.status, h.issues, h.occurred_at AS reported_at
              $from
             WHERE $where
             ORDER BY CASE h.status WHEN 'CRITICAL' THEN 0 WHEN 'DEGRADED' THEN 1 WHEN 'HEALTHY' THEN 2 ELSE 3 END,
                      d.device_id
             LIMIT :limit OFFSET :offset
            """.trimIndent(),
        )
            .params(params + page.params())
            .query { rs, _ ->
                FleetDeviceView(
                    deviceId = rs.getString("device_id"),
                    vehicleId = rs.getString("vehicle_id"),
                    connection = rs.connectionStatus("online"),
                    lastSeenAt = rs.getInstant("last_seen_at"),
                    status = rs.getEnumOrNull<HealthStatus>("status"),
                    issues = rs.getIssues(),
                    reportedAt = rs.getInstantOrNull("reported_at"),
                )
            }
            .list()
        return PageView(items, page.page, page.size, total)
    }

    /**
     * Ranking de risco: soma os pesos das severidades por câmera dentro da janela.
     * O CTE agrega e a função de janela RANK() numera, com empate para a mesma pontuação.
     */
    fun safetyRanking(window: TimeWindow, limit: Int): List<SafetyRankingEntry> =
        jdbc.sql(
            """
            WITH scored AS (
                SELECT s.device_id,
                       SUM($SEVERITY_WEIGHT)                                  AS risk_score,
                       COUNT(*)                                                AS total_events,
                       COUNT(*) FILTER (WHERE s.severity IN (:highSeverities)) AS high_severity_events,
                       MAX(s.occurred_at)                                      AS last_event_at
                  FROM safety_event s
                 WHERE s.occurred_at >= :from AND s.occurred_at < :to
                 GROUP BY s.device_id
            )
            SELECT RANK() OVER (ORDER BY sc.risk_score DESC) AS rank,
                   sc.device_id, d.vehicle_id, sc.risk_score, sc.total_events,
                   sc.high_severity_events, sc.last_event_at
              FROM scored sc
              JOIN device d ON d.device_id = sc.device_id
             ORDER BY sc.risk_score DESC, sc.device_id
             LIMIT :limit
            """.trimIndent(),
        )
            .params(mapOf(*window.params(), "highSeverities" to severitiesFrom(Severity.HIGH), "limit" to limit))
            .query { rs, _ ->
                SafetyRankingEntry(
                    rank = rs.getInt("rank"),
                    deviceId = rs.getString("device_id"),
                    vehicleId = rs.getString("vehicle_id"),
                    riskScore = rs.getLong("risk_score"),
                    totalEvents = rs.getLong("total_events"),
                    highSeverityEvents = rs.getLong("high_severity_events"),
                    lastEventAt = rs.getInstant("last_event_at"),
                )
            }
            .list()

    private fun count(sql: String, params: Map<String, Any>): Long =
        jdbc.sql(sql).params(params).query(Long::class.javaObjectType).single()

    private fun ResultSet.toHealthReport() = HealthReportView(
        eventId = getUuid("event_id"),
        status = getEnum("status"),
        issues = getIssues(),
        sdCard = SdCardInfo(status = getEnum("sd_card_status"), usedPercent = getIntOrNull("sd_card_used_percent")),
        connectivity = ConnectivityInfo(network = getEnum("network_type"), signalDbm = getIntOrNull("signal_dbm")),
        temperatureCelsius = getDoubleOrNull("temperature_celsius"),
        firmwareVersion = getString("firmware_version"),
        occurredAt = getInstant("occurred_at"),
        receivedAt = getInstant("received_at"),
    )

    private fun ResultSet.toSafetyEvent() = SafetyEventView(
        eventId = getUuid("event_id"),
        vehicleId = getString("vehicle_id"),
        category = getEnum("category"),
        severity = getEnum("severity"),
        speedKmh = getDoubleOrNull("speed_kmh"),
        location = getDoubleOrNull("latitude")?.let { latitude ->
            GeoPoint(latitude = latitude, longitude = getDouble("longitude"))
        },
        videoClipId = getString("video_clip_id"),
        occurredAt = getInstant("occurred_at"),
        receivedAt = getInstant("received_at"),
    )

    private fun ResultSet.getIssues(): List<HealthIssue> = getStringList("issues").map { enumValueOf<HealthIssue>(it) }

    private fun ResultSet.connectionStatus(column: String) =
        if (getBoolean(column)) ConnectionStatus.ONLINE else ConnectionStatus.OFFLINE

    private data class StatusRow(val status: HealthStatus?, val devices: Long, val online: Long)

    private companion object {
        const val HEALTH_COLUMNS = "h.event_id, h.status, h.issues, h.sd_card_status, h.sd_card_used_percent, " +
            "h.network_type, h.signal_dbm, h.temperature_celsius, h.firmware_version, h.occurred_at, h.received_at"

        /** Pesos vêm de [Severity]: a regra de pontuação fica num lugar só. */
        val SEVERITY_WEIGHT = Severity.entries.joinToString(" ", prefix = "CASE s.severity ", postfix = " END") {
            "WHEN '${it.name}' THEN ${it.weight}"
        }

        fun severitiesFrom(minimum: Severity) = Severity.entries.filter { it.weight >= minimum.weight }.map { it.name }

        fun TimeWindow.params() = arrayOf<Pair<String, Any>>("from" to from.toTimestamptz(), "to" to to.toTimestamptz())

        fun PageRequest.params() = mapOf("limit" to size, "offset" to offset)
    }
}

/**
 * WHERE montado a partir de filtros opcionais. As condições são trechos fixos escritos no
 * código e os valores vão sempre como parâmetros: nada vindo da requisição entra no SQL.
 */
private class SqlWhere {
    private val conditions = mutableListOf<String>()
    val params = mutableMapOf<String, Any>()

    fun and(condition: String, vararg values: Pair<String, Any>) = apply {
        conditions += condition
        params.putAll(values)
    }

    override fun toString() = conditions.ifEmpty { listOf("TRUE") }.joinToString(" AND ")
}
