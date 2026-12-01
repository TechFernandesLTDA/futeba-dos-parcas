package com.futebadosparcas.compose

/**
 * Android: o harness do `composeApp` não roda o modo bateria do iOS (que é o
 * `BateriaEmulador.swift`); a bateria Android injeta a sessão por outro caminho.
 */
internal actual fun isBateriaMode(): Boolean = false
