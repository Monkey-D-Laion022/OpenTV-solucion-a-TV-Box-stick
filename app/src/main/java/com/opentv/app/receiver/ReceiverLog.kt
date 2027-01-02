package com.opentv.app.receiver

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Registro corto (últimas 200 líneas) de lo que hace el receptor: sirve para ver por qué una app no lo encuentra o por qué falló un envío. */
object ReceiverLog {
    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines.asStateFlow()
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    fun add(msg: String) {
        val line = fmt.format(Date()) + "  " + msg
        _lines.value = (_lines.value + line).takeLast(200)
    }

    fun clear() { _lines.value = emptyList() }
    fun text(): String = _lines.value.joinToString("\n")
}
