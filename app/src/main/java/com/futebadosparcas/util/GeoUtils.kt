package com.futebadosparcas.util

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Utilitários geográficos compartilhados (fórmula de Haversine).
 */
object GeoUtils {

    private const val EARTH_RADIUS_KM = 6371.0
    private const val EARTH_RADIUS_METERS = 6371000.0

    /**
     * Calcula a distância entre duas coordenadas em quilômetros.
     */
    fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        return haversine(lat1, lon1, lat2, lon2, EARTH_RADIUS_KM)
    }

    /**
     * Calcula a distância entre duas coordenadas em metros.
     */
    fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        return haversine(lat1, lon1, lat2, lon2, EARTH_RADIUS_METERS)
    }

    private fun haversine(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double,
        radius: Double
    ): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2).pow(2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return radius * c
    }
}
