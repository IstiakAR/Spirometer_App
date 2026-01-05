package com.example.spirometer.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private val Context.dataStore by preferencesDataStore(name = "spirometer")

class SpirometerHistoryStore(
    private val context: Context,
) {
    private val historyKey = stringPreferencesKey("@spirometer/history")

    val history: Flow<List<SpirometerSession>> = context.dataStore.data.map { prefs ->
        withContext(Dispatchers.Default) {
            decodeSessions(prefs[historyKey])
        }
    }

    suspend fun replaceHistory(sessions: List<SpirometerSession>) {
        context.dataStore.edit { prefs ->
            prefs[historyKey] = encodeSessions(sessions)
        }
    }

    private fun encodeSessions(sessions: List<SpirometerSession>): String {
        val array = JSONArray()
        sessions.forEach { session ->
            array.put(
                JSONObject()
                    .put("id", session.id)
                    .put("startedAt", session.startedAt)
                    .put("endedAt", session.endedAt)
                    .put("sampleCount", session.sampleCount)
                    .put("deviceStartMs", session.deviceStartMs)
                    .put("deviceDurationMs", session.deviceDurationMs)
                    .put("ir1Detected", session.ir1Detected)
                    .put("ir2Detected", session.ir2Detected)
                    .put("ir3Detected", session.ir3Detected)
                    .put("notes", session.notes)
            )
        }
        return array.toString()
    }

    private fun decodeSessions(raw: String?): List<SpirometerSession> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    add(
                        SpirometerSession(
                            id = obj.getString("id"),
                            startedAt = obj.getLong("startedAt"),
                            endedAt = obj.getLong("endedAt"),
                            sampleCount = obj.getInt("sampleCount"),
                            deviceStartMs = obj.optLong("deviceStartMs").takeIf { obj.has("deviceStartMs") && !obj.isNull("deviceStartMs") },
                            deviceDurationMs = obj.optLong("deviceDurationMs").takeIf { obj.has("deviceDurationMs") && !obj.isNull("deviceDurationMs") },
                            ir1Detected = obj.optInt("ir1Detected").takeIf { obj.has("ir1Detected") && !obj.isNull("ir1Detected") },
                            ir2Detected = obj.optInt("ir2Detected").takeIf { obj.has("ir2Detected") && !obj.isNull("ir2Detected") },
                            ir3Detected = obj.optInt("ir3Detected").takeIf { obj.has("ir3Detected") && !obj.isNull("ir3Detected") },
                            notes = obj.optString("notes").takeIf { it.isNotBlank() }
                        )
                    )
                }
            }
        }.getOrElse { emptyList() }
    }
}
