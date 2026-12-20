package com.cobra.asistente

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

object Nav { var lastDest: String = "" }

/** Tiempo y distancia con la API de rutas de Google (necesita tu clave en Ajustes + permiso de ubicación). */
object Routes {
    @SuppressLint("MissingPermission")
    private fun lastLocation(ctx: Context): Location? {
        if (!ctx.has(Manifest.permission.ACCESS_FINE_LOCATION)) return null
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        return lm.getProviders(true).mapNotNull { lm.getLastKnownLocation(it) }.maxByOrNull { it.time }
    }

    suspend fun estimate(ctx: Context, dest: String): String? = withContext(Dispatchers.IO) {
        val key = Prefs.get(ctx, "routesKey")
        if (key.isBlank()) return@withContext null
        val loc = lastLocation(ctx) ?: return@withContext null
        try {
            val body = JSONObject()
                .put("origin", JSONObject().put("location", JSONObject().put("latLng",
                    JSONObject().put("latitude", loc.latitude).put("longitude", loc.longitude))))
                .put("destination", JSONObject().put("address", dest))
                .put("travelMode", "DRIVE")
                .put("routingPreference", "TRAFFIC_AWARE")
                .put("languageCode", "es-419")
            val text = Http.post(
                "https://routes.googleapis.com/directions/v2:computeRoutes",
                mapOf(
                    "content-type" to "application/json",
                    "X-Goog-Api-Key" to key,
                    "X-Goog-FieldMask" to "routes.duration,routes.distanceMeters"
                ), body.toString()
            )
            val r = JSONObject(text).getJSONArray("routes").getJSONObject(0)
            val secs = r.getString("duration").removeSuffix("s").toDouble().toInt()
            val km = r.getInt("distanceMeters") / 1000.0
            "" + ((secs + 30) / 60) + " minutos, " + String.format("%.1f", km) + " km"
        } catch (e: Exception) { null }
    }
}
