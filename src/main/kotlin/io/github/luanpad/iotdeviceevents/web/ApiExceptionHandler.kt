package io.github.luanpad.iotdeviceevents.web

import io.github.luanpad.iotdeviceevents.domain.InvalidDeviceEventException
import io.github.luanpad.iotdeviceevents.ingestion.EventPublishingException
import io.github.luanpad.iotdeviceevents.query.DeviceNotFoundException
import io.github.luanpad.iotdeviceevents.query.InvalidQueryException
import org.slf4j.LoggerFactory
import org.springframework.beans.TypeMismatchException
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.context.request.WebRequest
import org.springframework.web.method.annotation.HandlerMethodValidationException
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler
import tools.jackson.core.JacksonException
import java.time.Instant

/** Erros no formato Problem Details (RFC 9457), com a lista de problemas em `errors`. */
@RestControllerAdvice
class ApiExceptionHandler : ResponseEntityExceptionHandler() {

    @ExceptionHandler(InvalidDeviceEventException::class)
    fun handleInvalidEvent(ex: InvalidDeviceEventException): ProblemDetail =
        problem(HttpStatus.BAD_REQUEST, "Evento inválido", "O evento não passou na validação.", ex.violations)

    @ExceptionHandler(EventPublishingException::class)
    fun handlePublishingFailure(ex: EventPublishingException): ResponseEntity<ProblemDetail> {
        log.warn("Kafka indisponível ao publicar o evento {}", ex.eventId, ex)
        val body = problem(
            HttpStatus.SERVICE_UNAVAILABLE,
            "Kafka indisponível",
            "Não foi possível publicar o evento agora. Reenvie com o mesmo eventId.",
        )
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
            .header(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS)
            .body(body)
    }

    @ExceptionHandler(DeviceNotFoundException::class)
    fun handleDeviceNotFound(ex: DeviceNotFoundException): ProblemDetail =
        problem(HttpStatus.NOT_FOUND, "Câmera não encontrada", "Nenhum evento da câmera ${ex.deviceId} foi recebido.")

    @ExceptionHandler(InvalidQueryException::class)
    fun handleInvalidQuery(ex: InvalidQueryException): ProblemDetail =
        problem(HttpStatus.BAD_REQUEST, "Consulta inválida", ex.message ?: "Parâmetros de consulta inválidos.")

    /** Parâmetro que não converte para o tipo esperado (ex.: status=BROKEN, from=08/12/2026). */
    override fun handleTypeMismatch(
        ex: TypeMismatchException,
        headers: HttpHeaders,
        status: HttpStatusCode,
        request: WebRequest,
    ): ResponseEntity<Any>? {
        val name = (ex as? MethodArgumentTypeMismatchException)?.name ?: ex.propertyName
        val requiredType = ex.requiredType
        val detail = buildString {
            append("Valor inválido para '$name': '${ex.value}'.")
            if (requiredType?.isEnum == true) {
                append(" Valores aceitos: ${requiredType.enumConstants.joinToString(", ")}.")
            }
            if (requiredType == Instant::class.java) {
                append(" Use o formato ISO-8601, ex.: 2026-12-08T12:00:00Z.")
            }
        }
        return handleExceptionInternal(ex, problem(status, "Parâmetro inválido", detail), headers, status, request)
    }

    override fun handleHttpMessageNotReadable(
        ex: HttpMessageNotReadableException,
        headers: HttpHeaders,
        status: HttpStatusCode,
        request: WebRequest,
    ): ResponseEntity<Any>? =
        handleExceptionInternal(ex, problem(status, "JSON inválido", describe(ex)), headers, status, request)

    override fun handleHandlerMethodValidationException(
        ex: HandlerMethodValidationException,
        headers: HttpHeaders,
        status: HttpStatusCode,
        request: WebRequest,
    ): ResponseEntity<Any>? {
        val errors = ex.parameterValidationResults.flatMap { result ->
            result.resolvableErrors.map { "${result.methodParameter.parameterName}: ${it.defaultMessage}" }
        }
        val body = problem(status, "Parâmetros inválidos", "Um ou mais parâmetros são inválidos.", errors.sorted())
        return handleExceptionInternal(ex, body, headers, status, request)
    }

    /** Aponta o campo com problema (ex.: `data.location.latitude`) sem expor detalhes internos. */
    private fun describe(ex: HttpMessageNotReadableException): String {
        val jsonError = generateSequence<Throwable>(ex) { it.cause }
            .filterIsInstance<JacksonException>()
            .firstOrNull()
        val path = jsonError?.path.orEmpty()
            .joinToString("") { ref -> ref.propertyName?.let { ".$it" } ?: "[${ref.index}]" }
            .removePrefix(".")
        return if (path.isEmpty()) {
            "Corpo da requisição ausente ou JSON malformado."
        } else {
            "Campo ausente ou com valor inválido: $path"
        }
    }

    private fun problem(
        status: HttpStatusCode,
        title: String,
        detail: String,
        errors: List<String>? = null,
    ): ProblemDetail = ProblemDetail.forStatusAndDetail(status, detail).apply {
        this.title = title
        errors?.let { setProperty("errors", it) }
    }

    private companion object {
        const val RETRY_AFTER_SECONDS = "5"
        val log = LoggerFactory.getLogger(ApiExceptionHandler::class.java)
    }
}
