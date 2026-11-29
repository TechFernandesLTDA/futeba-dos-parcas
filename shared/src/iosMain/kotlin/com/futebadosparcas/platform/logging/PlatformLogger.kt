package com.futebadosparcas.platform.logging

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.cstr
import kotlinx.cinterop.memScoped
import platform.posix.fputs
import platform.posix.stderr

/**
 * Implementacao iOS do PlatformLogger.
 *
 * Escreve em `stderr` **e** em `stdout` (println). O `println` sozinho não serve
 * para diagnostico no Simulador: o stdout do Kotlin/Native não chega ao log
 * unificado (`xcrun simctl spawn <dev> log stream`), então as mensagens se
 * perdiam. O `stderr` aparece la, e por isso e o canal usado de verdade (#4431).
 *
 * Nao usa `NSLog("...%@", kotlinString)`: no Kotlin/Native um `String` nao e um
 * objeto Objective-C, e o `%@` lia ponteiro invalido (SIGSEGV ao abrir Locais no
 * build 28). `fputs` recebe um `const char*` de verdade, sem variadicos.
 *
 * Formato: [TAG] NIVEL: mensagem
 */
actual object PlatformLogger {
    actual fun d(tag: String, message: String) {
        escrever("[$tag] DEBUG: $message")
    }

    actual fun i(tag: String, message: String) {
        escrever("[$tag] INFO: $message")
    }

    actual fun w(tag: String, message: String) {
        escrever("[$tag] WARNING: $message")
    }

    actual fun e(tag: String, message: String, throwable: Throwable?) {
        val linha = if (throwable != null) {
            "[$tag] ERROR: $message | Exception: ${throwable.message ?: "null"} | " +
                "Stacktrace: ${throwable.stackTraceToString()}"
        } else {
            "[$tag] ERROR: $message"
        }
        escrever(linha)
    }

    @OptIn(ExperimentalForeignApi::class)
    private fun escrever(linha: String) {
        println(linha)
        memScoped {
            fputs("$linha\n".cstr.getPointer(memScope), stderr)
        }
    }
}
