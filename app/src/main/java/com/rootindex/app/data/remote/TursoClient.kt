package com.rootindex.app.data.remote

import com.rootindex.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class Stmt(val sql: String, val args: List<Any?> = emptyList())

typealias Row = List<String?>

class TursoException(message: String) : Exception(message)

/** Minimal Turso (libSQL) client over the HTTP /v2/pipeline API. */
object TursoClient {

    private val endpoint: String
        get() = BuildConfig.TURSO_URL.replace("libsql://", "https://").trimEnd('/') + "/v2/pipeline"

    /** Runs the statements in order on one stream. Returns the rows of each statement. */
    suspend fun execute(stmts: List<Stmt>): List<List<Row>> = withContext(Dispatchers.IO) {
        if (BuildConfig.TURSO_TOKEN.isBlank()) throw TursoException("TURSO_TOKEN is empty in this build")

        val requests = JSONArray()
        stmts.forEach {
            requests.put(JSONObject().put("type", "execute").put("stmt", stmtJson(it)))
        }
        requests.put(JSONObject().put("type", "close"))
        val body = JSONObject().put("requests", requests).toString()

        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 30_000
            doOutput = true
            setRequestProperty("Authorization", "Bearer ${BuildConfig.TURSO_TOKEN}")
            setRequestProperty("Content-Type", "application/json")
        }
        try {
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw TursoException("HTTP $code: ${text.take(300)}")
            parse(text, stmts.size)
        } finally {
            conn.disconnect()
        }
    }

    suspend fun query(sql: String, vararg args: Any?): List<Row> =
        execute(listOf(Stmt(sql, args.toList()))).first()

    private fun stmtJson(s: Stmt): JSONObject {
        val args = JSONArray()
        s.args.forEach { a ->
            args.put(
                when (a) {
                    null -> JSONObject().put("type", "null")
                    is String -> JSONObject().put("type", "text").put("value", a)
                    is Boolean -> JSONObject().put("type", "integer").put("value", if (a) "1" else "0")
                    is Int, is Long -> JSONObject().put("type", "integer").put("value", a.toString())
                    is Number -> JSONObject().put("type", "float").put("value", a.toDouble())
                    else -> JSONObject().put("type", "text").put("value", a.toString())
                }
            )
        }
        return JSONObject().put("sql", s.sql).put("args", args)
    }

    private fun parse(text: String, count: Int): List<List<Row>> {
        val results = JSONObject(text).getJSONArray("results")
        val out = ArrayList<List<Row>>()
        for (i in 0 until count) {
            val r = results.getJSONObject(i)
            if (r.optString("type") == "error") {
                throw TursoException(r.optJSONObject("error")?.optString("message") ?: "unknown Turso error")
            }
            val rowsJson = r.getJSONObject("response").getJSONObject("result").getJSONArray("rows")
            val rows = ArrayList<Row>()
            for (j in 0 until rowsJson.length()) {
                val cells = rowsJson.getJSONArray(j)
                rows.add((0 until cells.length()).map { k ->
                    val c = cells.getJSONObject(k)
                    if (c.optString("type") == "null") null else c.optString("value")
                })
            }
            out.add(rows)
        }
        return out
    }
}
