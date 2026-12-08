package com.nabajyoti.systemdesign.week6.hls

import spock.lang.Specification
import spock.lang.TempDir

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.Arrays

class HlsServerSpec extends Specification {
    @TempDir
    Path mediaDirectory

    // Checks that HTTP clients receive an HLS playlist and its referenced segment with the expected content and headers.
    def "serves an HLS playlist and its referenced segment"() {
        given:
        String playlistBody = "#EXTM3U\n#EXTINF:4.0,\nsegment000.ts\n#EXT-X-ENDLIST\n"
        Files.writeString(mediaDirectory.resolve("index.m3u8"), playlistBody)

        byte[] segmentBytes = "test segment bytes".getBytes(StandardCharsets.UTF_8)
        Files.write(mediaDirectory.resolve("segment000.ts"), segmentBytes)

        def server = new HlsServer(mediaDirectory, 0)
        boolean started = false

        when:
        int port = server.start()
        started = true

        def client = HttpClient.newHttpClient()
        def playlistResponse = client.send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/index.m3u8"))
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        )
        def segmentResponse = client.send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/segment000.ts"))
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofByteArray()
        )

        then:
        playlistResponse.statusCode() == 200
        playlistResponse.body() == playlistBody
        playlistResponse.headers().firstValue("Content-Type").orElse("") == "application/vnd.apple.mpegurl"
        playlistResponse.headers().firstValue("Access-Control-Allow-Origin").orElse("") == "*"

        segmentResponse.statusCode() == 200
        Arrays.equals(segmentBytes, segmentResponse.body())
        segmentResponse.headers().firstValue("Content-Type").orElse("") == "video/mp2t"

        cleanup:
        if (started) {
            server.close()
        }
    }
}
