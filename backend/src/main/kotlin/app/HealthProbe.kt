package fi.aalto.cs.hanami.app

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import kotlin.system.exitProcess

object HealthProbe {
    @JvmStatic
    fun main(args: Array<String>) {
        val target = args.firstOrNull() ?: "http://127.0.0.1:8088/health/ready"
        val status =
            runCatching {
                HttpClient
                    .newBuilder()
                    .connectTimeout(Duration.ofSeconds(3))
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build()
                    .send(
                        HttpRequest
                            .newBuilder(URI(target))
                            .timeout(Duration.ofSeconds(4))
                            .GET()
                            .build(),
                        HttpResponse.BodyHandlers.discarding(),
                    ).statusCode()
            }.getOrNull()
        if (status !in 200..299) exitProcess(1)
    }
}
