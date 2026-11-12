package ai.etti.clawhark.companion.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Minimal HTTPS helper. The only hosts ever contacted are Google's OAuth and Drive APIs. */
internal object Http {
    data class Response(val code: Int, val body: String) {
        val ok get() = code in 200..299
    }

    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000

    /** Returns null on a network failure (offline, DNS, timeout). */
    suspend fun postForm(url: String, vararg params: Pair<String, String>): Response? =
        withContext(Dispatchers.IO) {
            runCatching {
                val conn = open(url)
                try {
                    conn.requestMethod = "POST"
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                    conn.outputStream.use { it.write(formBody(*params).toByteArray()) }
                    read(conn)
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()
        }

    suspend fun get(url: String, bearer: String): Response? = withContext(Dispatchers.IO) {
        runCatching {
            val conn = open(url)
            try {
                conn.setRequestProperty("Authorization", "Bearer $bearer")
                read(conn)
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun formBody(vararg params: Pair<String, String>) =
        params.joinToString("&") { (k, v) -> "${encode(k)}=${encode(v)}" }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = CONNECT_TIMEOUT_MS
        readTimeout = READ_TIMEOUT_MS
    }

    private fun read(conn: HttpURLConnection): Response {
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        return Response(code, stream?.bufferedReader()?.use { it.readText() }.orEmpty())
    }
}
