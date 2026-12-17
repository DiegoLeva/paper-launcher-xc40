package com.matteolobello.launcher.volvo.api

import okhttp3.Interceptor
import okhttp3.Response

/**
 * Log HTTP minimo, solo nelle build di debug. Non scrive mai header, corpi o query:
 * solo metodo, percorso con il VIN oscurato, codice di risposta e durata.
 */
class RedactingLogInterceptor(private val log: (String) -> Unit) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val start = System.nanoTime()
        val path = redactPath(request.url.encodedPath)
        return try {
            val response = chain.proceed(request)
            val ms = (System.nanoTime() - start) / 1_000_000
            log("${request.method} ${request.url.host}$path -> ${response.code} (${ms} ms)")
            response
        } catch (e: Exception) {
            log("${request.method} ${request.url.host}$path -> ${e.javaClass.simpleName}")
            throw e
        }
    }

    companion object {
        /** Oscura il segmento dopo `/vehicles/` (il VIN). */
        fun redactPath(path: String): String =
            path.replace(Regex("(/vehicles/)[^/]+"), "$1***")
    }
}
