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

    // Checks that a request for a file that is not under the media directory returns 404.
    def "returns 404 for a missing media file"() {
        given:
        def server = new HlsServer(mediaDirectory, 0)
        boolean started = false

        when:
        int port = server.start()
        started = true

        def response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/missing.m3u8"))
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        )

        then:
        response.statusCode() == 404
        response.headers().firstValue("Access-Control-Allow-Origin").orElse("") == "*"

        cleanup:
        if (started) {
            server.close()
        }
    }

    // Checks that a path-traversal URL cannot escape the media directory.
    def "returns 404 for a path that escapes the media directory"() {
        given:
        Files.writeString(mediaDirectory.resolve("index.m3u8"), "#EXTM3U\n#EXT-X-ENDLIST\n")
        def server = new HlsServer(mediaDirectory, 0)
        boolean started = false

        when:
        int port = server.start()
        started = true

        def response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/../index.m3u8"))
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        )

        then:
        response.statusCode() == 404

        cleanup:
        if (started) {
            server.close()
        }
    }

    // Checks that non-GET methods are rejected so only file reads are allowed.
    def "returns 405 for a non-GET request"() {
        given:
        Files.writeString(mediaDirectory.resolve("index.m3u8"), "#EXTM3U\n#EXT-X-ENDLIST\n")
        def server = new HlsServer(mediaDirectory, 0)
        boolean started = false

        when:
        int port = server.start()
        started = true

        def response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/index.m3u8"))
                        .POST(HttpRequest.BodyPublishers.noBody())
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        )

        then:
        response.statusCode() == 405
        response.headers().firstValue("Allow").orElse("") == "GET"
        response.headers().firstValue("Access-Control-Allow-Origin").orElse("") == "*"

        cleanup:
        if (started) {
            server.close()
        }
    }


    // Checks that the CLI entry point starts a server that serves a playlist from a media directory argument.
    def "createAndStart serves a playlist from the media directory argument"() {
        given:
        String playlistBody = "#EXTM3U\n#EXTINF:4.0,\nsegment000.ts\n#EXT-X-ENDLIST\n"
        Files.writeString(mediaDirectory.resolve("index.m3u8"), playlistBody)
        boolean started = false
        HlsServer server = null

        when:
        server = HlsServerMain.createAndStart([mediaDirectory.toString(), "0"] as String[])
        started = true

        def response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.getBoundPort() + "/index.m3u8"))
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        )

        then:
        response.statusCode() == 200
        response.body() == playlistBody

        cleanup:
        if (started) {
            server.close()
        }
    }
}
