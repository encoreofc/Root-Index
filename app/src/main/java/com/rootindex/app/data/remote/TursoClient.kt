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
    suspend fun execute(stmts: List<Stmt>): List<List<Row>> {
        val text = send(stmts.map { JSONObject().put("type", "execute").put("stmt", stmtJson(it)) })
        return stmts.indices.map { rowsOf(resultOf(text, it)) }
    }

    private suspend fun send(items: List<JSONObject>): String = withContext(Dispatchers.IO) {
        if (BuildConfig.TURSO_TOKEN.isBlank()) throw TursoException("TURSO_TOKEN is empty in this build")

        val requests = JSONArray()
        items.forEach { requests.put(it) }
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
            text
        } finally {
            conn.disconnect()
        }
    }

    /**
     * All-or-nothing write using a Hrana batch: each step runs only if the previous one succeeded,
     * COMMIT runs only after the last statement, otherwise ROLLBACK.
     */
    suspend fun transaction(stmts: List<Stmt>) {
        val all = listOf(Stmt("BEGIN")) + stmts + Stmt("COMMIT")
        val steps = JSONArray()
        all.forEachIndexed { i, s ->
            val step = JSONObject().put("stmt", stmtJson(s))
            if (i > 0) step.put("condition", okCondition(i - 1))
            steps.put(step)
        }
        steps.put(
            JSONObject()
                .put("stmt", stmtJson(Stmt("ROLLBACK")))
                .put("condition", JSONObject().put("type", "not").put("cond", okCondition(all.lastIndex)))
        )
        val request = JSONObject().put("type", "batch").put("batch", JSONObject().put("steps", steps))
        val result = resultOf(send(listOf(request)), 0)
        val errors = result.getJSONArray("step_errors")
        for (i in 0 until errors.length()) {
            if (!errors.isNull(i)) {
                throw TursoException(errors.getJSONObject(i).optString("message", "transaction failed"))
            }
        }
        if (result.getJSONArray("step_results").isNull(all.lastIndex)) {
            throw TursoException("Transaction was not committed")
        }
    }

    private fun okCondition(step: Int) = JSONObject().put("type", "ok").put("step", step)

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

    private fun resultOf(text: String, index: Int): JSONObject {
        val r = JSONObject(text).getJSONArray("results").getJSONObject(index)
        if (r.optString("type") == "error") {
            throw TursoException(r.optJSONObject("error")?.optString("message") ?: "unknown Turso error")
        }
        return r.getJSONObject("response").getJSONObject("result")
    }

    private fun rowsOf(result: JSONObject): List<Row> {
        val rowsJson = result.getJSONArray("rows")
        return (0 until rowsJson.length()).map { j ->
            val cells = rowsJson.getJSONArray(j)
            (0 until cells.length()).map { k ->
                val c = cells.getJSONObject(k)
                if (c.optString("type") == "null") null else c.optString("value")
            }
        }
    }
}
