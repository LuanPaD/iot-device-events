package io.github.luanpad.iotdeviceevents.persistence

import java.sql.ResultSet
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

// O driver do PostgreSQL mapeia TIMESTAMPTZ para OffsetDateTime; a aplicação trabalha
// com Instant. Estas extensões concentram as conversões entre os dois mundos.

fun Instant.toTimestamptz(): OffsetDateTime = atOffset(ZoneOffset.UTC)

fun ResultSet.getInstant(column: String): Instant =
    getObject(column, OffsetDateTime::class.java).toInstant()

fun ResultSet.getInstantOrNull(column: String): Instant? =
    getObject(column, OffsetDateTime::class.java)?.toInstant()

fun ResultSet.getUuid(column: String): UUID = getObject(column, UUID::class.java)

fun ResultSet.getDoubleOrNull(column: String): Double? = (getObject(column) as Number?)?.toDouble()

fun ResultSet.getIntOrNull(column: String): Int? = (getObject(column) as Number?)?.toInt()

fun ResultSet.getStringList(column: String): List<String> =
    (getArray(column)?.array as Array<*>?)?.map { it as String }.orEmpty()

inline fun <reified E : Enum<E>> ResultSet.getEnum(column: String): E = enumValueOf(getString(column))

inline fun <reified E : Enum<E>> ResultSet.getEnumOrNull(column: String): E? =
    getString(column)?.let { enumValueOf<E>(it) }
