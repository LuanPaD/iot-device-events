package io.github.luanpad.iotdeviceevents.observability

import org.slf4j.MDC

/**
 * Coloca os pares no MDC enquanto o bloco roda. Eles aparecem em todo log emitido dentro
 * do bloco (inclusive de bibliotecas) e viram campos no log estruturado em JSON.
 */
inline fun <T> withLogContext(vararg entries: Pair<String, Any?>, block: () -> T): T {
    val previous = MDC.getCopyOfContextMap()
    entries.forEach { (key, value) -> MDC.put(key, value?.toString()) }
    try {
        return block()
    } finally {
        if (previous == null) MDC.clear() else MDC.setContextMap(previous)
    }
}
