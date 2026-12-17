package com.matteolobello.launcher.volvo

import com.matteolobello.launcher.volvo.data.KeyValueStore
import com.matteolobello.launcher.volvo.data.VolvoConfig
import com.matteolobello.launcher.volvo.data.VolvoConfigStore
import org.json.JSONObject

/** Archivio in memoria al posto di SecureStore/PrefsStore nei test JVM. */
class InMemoryStore : KeyValueStore {
    val map = LinkedHashMap<String, String>()
    override fun put(key: String, value: String?) {
        if (value == null) map.remove(key) else map[key] = value
    }
    override fun get(key: String): String? = map[key]
    override fun remove(key: String) {
        map.remove(key)
    }
    override fun clear() = map.clear()
}

/** Orologio manuale per i test. */
class FakeClock(var now: Long = 1_797_500_000_000L) : () -> Long {
    override fun invoke(): Long = now
    fun advance(millis: Long) {
        now += millis
    }
}

fun fixture(name: String): String =
    requireNotNull(object {}.javaClass.getResource("/fixtures/$name")) { "fixture mancante: $name" }
        .readText(Charsets.UTF_8)

fun fixtureJson(name: String): JSONObject = JSONObject(fixture(name))

/** Configurazione finta: nessun valore reale. */
fun testConfigStore(redirectUri: String = "https://example.test/callback/"): VolvoConfigStore =
    VolvoConfigStore(InMemoryStore()).apply {
        save(
            VolvoConfig(
                apiKey = "test-api-key",
                clientId = "test-client",
                clientSecret = "test-secret",
                redirectUri = redirectUri,
            )
        )
    }
