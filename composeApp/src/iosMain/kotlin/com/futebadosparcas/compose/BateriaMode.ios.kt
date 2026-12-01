package com.futebadosparcas.compose

import platform.Foundation.NSProcessInfo

/** Lê `FUTEBA_BATERIA=1` do ambiente (o roteiro passa via `simctl`/XCUITest). */
internal actual fun isBateriaMode(): Boolean =
    NSProcessInfo.processInfo.environment["FUTEBA_BATERIA"] == "1"
