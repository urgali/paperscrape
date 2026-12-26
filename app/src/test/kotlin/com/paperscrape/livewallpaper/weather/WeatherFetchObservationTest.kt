package com.paperscrape.livewallpaper.weather

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress

/**
 * **What a provider's fetch makes of an answer is one function for the three** ([WeatherHttp.fetchObservation]): a body
 * its parser reads is the observation, a body it cannot read is a malformed response, and a request that failed is that
 * failure. Against a server on this machine, with Open-Meteo's own parser.
 */
class WeatherFetchObservationTest {

    private lateinit var server: HttpServer
    private var status = 200
    private var body = ""

    @Before
    fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/current") { exchange ->
            val bytes = body.toByteArray()
            exchange.sendResponseHeaders(status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
            if (bytes.isNotEmpty()) exchange.responseBody.use { it.write(bytes) }
            exchange.close()
        }
        server.start()
    }

    @After
    fun stop() = server.stop(0)

    private fun fetch(status: Int, body: String): WeatherFetchResult {
        this.status = status
        this.body = body
        return runBlocking {
            WeatherHttp.fetchObservation("http://127.0.0.1:${server.address.port}/current") { OpenMeteoProvider.parse(it) }
        }
    }

    @Test
    fun `a body the parser reads is the observation`() {
        val result = fetch(200, """{"current":{"cloud_cover":40,"weather_code":3}}""")
        val observation = (result as WeatherFetchResult.Success).observation
        assertEquals(40, observation.cloudCoverPercent)
        assertEquals(WeatherCondition.CLOUDY, observation.condition)
    }

    @Test
    fun `a body the parser cannot read is a malformed response`() {
        assertEquals(
            WeatherFetchResult.Failed(WeatherFailure.MALFORMED_RESPONSE),
            fetch(200, """{"no":"current"}"""),
        )
    }

    @Test
    fun `a request that failed is its failure`() {
        assertEquals(
            WeatherFetchResult.Failed(WeatherFailure.HTTP_ERROR),
            fetch(503, ""),
        )
        assertEquals(WeatherFetchResult.Failed(WeatherFailure.RATE_LIMITED), fetch(429, ""))
    }
}
