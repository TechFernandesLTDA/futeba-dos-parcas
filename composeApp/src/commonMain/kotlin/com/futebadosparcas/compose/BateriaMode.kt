package com.futebadosparcas.compose

/**
 * Modo bateria de testes (`scripts/bateria`): quando ligado, o app sobe no
 * projeto demo apontando para o Firebase Emulator Suite e faz login automático
 * com a conta semeada (ver `BateriaEmulador.swift`).
 *
 * O login automático é assíncrono, então a navegação precisa esperar a sessão
 * existir antes de escolher a tela inicial — senão o app abre no Welcome e o
 * roteiro automatizado não alcança as telas internas (#4671).
 *
 * No Android é sempre `false`: a bateria do Android injeta a sessão por outro
 * caminho (ver `ambienteBateria` em `EnvironmentBateria.kt`).
 */
internal expect fun isBateriaMode(): Boolean
