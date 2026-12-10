package com.nabajyoti.systemdesign.week6.upload

import spock.lang.Specification
import spock.lang.TempDir

import java.net.Socket
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

class UploadServerSpec extends Specification {
    @TempDir
    Path uploadDirectory

    UploadServer server

    def cleanup() {
        if (server != null) {
            server.close()
        }
    }

    // Checks that start listens on 127.0.0.1 and close makes a later connection fail.
    def "listens on loopback and refuses connections after close"() {
        given:
        server = new UploadServer(uploadDirectory, 0)

        when:
        int port = server.start()
        def socket = new Socket("127.0.0.1", port)
        socket.close()

        then:
        port > 0

        when:
        server.close()
        server = null
        new Socket("127.0.0.1", port)

        then:
        thrown(IOException)
    }

    // Checks that GET is rejected with 405 and stores no file.
    def "rejects GET without storing a file"() {
        given:
        server = new UploadServer(uploadDirectory, 0)
        int port = server.start()

        when:
        int status = sendRaw(port, "GET /upload HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n")

        then:
        status == 405
        uploadDirectoryIsEmpty()
    }

    // Checks that POST without Content-Length is rejected with 400 and stores no file.
    def "rejects POST without content length without storing a file"() {
        given:
        server = new UploadServer(uploadDirectory, 0)
        int port = server.start()

        when:
        int status = sendRaw(port, "POST /upload HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n")

        then:
        status == 400
        uploadDirectoryIsEmpty()
    }

    // Checks that POST to a path other than /upload is rejected with 404 and stores no file.
    def "rejects POST to another path without storing a file"() {
        given:
        server = new UploadServer(uploadDirectory, 0)
        int port = server.start()

        when:
        int status = sendRaw(port, "POST /other HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Length: 0\r\n\r\n")

        then:
        status == 404
        uploadDirectoryIsEmpty()
    }

    // Checks that a header block larger than 8KB is rejected with 400 and stores no file.
    def "rejects headers larger than eight kilobytes without storing a file"() {
        given:
        server = new UploadServer(uploadDirectory, 0)
        int port = server.start()
        String padding = "X-Pad: " + ("a" * 8200) + "\r\n\r\n"

        when:
        int status = sendRaw(port, "POST /upload HTTP/1.1\r\n" + padding)

        then:
        status == 400
        uploadDirectoryIsEmpty()
    }

    // Checks that a 20000-byte POST body is stored as upload.bin and returns 201.
    def "stores a multi-buffer POST body as upload.bin"() {
        given:
        server = new UploadServer(uploadDirectory, 0)
        int port = server.start()
        byte[] body = new byte[20000]
        Arrays.fill(body, (byte) 7)
        String headers = "POST /upload HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Length: 20000\r\n\r\n"

        when:
        int status = sendRaw(port, headers, body)

        then:
        status == 201
        Files.readAllBytes(uploadDirectory.resolve("upload.bin")) == body
    }

    // Checks that a zero-length POST stores an empty upload.bin and returns 201.
    def "stores an empty POST body as upload.bin"() {
        given:
        server = new UploadServer(uploadDirectory, 0)
        int port = server.start()

        when:
        int status = sendRaw(port, "POST /upload HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Length: 0\r\n\r\n")

        then:
        status == 201
        Files.size(uploadDirectory.resolve("upload.bin")) == 0
    }

    // Checks that a short POST body returns 400 and leaves the upload directory empty.
    def "rejects a short body without storing a file"() {
        given:
        server = new UploadServer(uploadDirectory, 0)
        int port = server.start()
        byte[] body = new byte[10]
        String headers = "POST /upload HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Length: 1000\r\n\r\n"

        when:
        int status = sendShortBody(port, headers, body)

        then:
        status == 400
        uploadDirectoryIsEmpty()
    }

    // Checks that a short POST does not replace an existing upload.bin.
    def "keeps an existing file when a later upload is short"() {
        given:
        byte[] original = "keep-me".getBytes(StandardCharsets.UTF_8)
        Files.write(uploadDirectory.resolve("upload.bin"), original)
        server = new UploadServer(uploadDirectory, 0)
        int port = server.start()
        byte[] body = new byte[10]
        String headers = "POST /upload HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Length: 1000\r\n\r\n"

        when:
        int status = sendShortBody(port, headers, body)

        then:
        status == 400
        Files.readAllBytes(uploadDirectory.resolve("upload.bin")) == original
        !Files.exists(uploadDirectory.resolve("upload.bin.partial"))
    }

    // Checks that X-Filename report.bin stores the body under that name and returns 201.
    def "stores the body under a plain X-Filename"() {
        given:
        server = new UploadServer(uploadDirectory, 0)
        int port = server.start()
        byte[] body = "named".getBytes(StandardCharsets.UTF_8)
        String headers = "POST /upload HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Length: 5\r\nX-Filename: report.bin\r\n\r\n"

        when:
        int status = sendRaw(port, headers, body)

        then:
        status == 201
        Files.readAllBytes(uploadDirectory.resolve("report.bin")) == body
        !Files.exists(uploadDirectory.resolve("upload.bin"))
    }

    // Checks that X-Filename values that are not a single plain name return 400 and store no file.
    def "rejects unsafe X-Filename values without storing a file"() {
        given:
        server = new UploadServer(uploadDirectory, 0)
        int port = server.start()
        String headers = "POST /upload HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Length: 0\r\nX-Filename: " + name + "\r\n\r\n"

        when:
        int status = sendRaw(port, headers)

        then:
        status == 400
        uploadDirectoryIsEmpty()

        where:
        name << ["../x", "a/b", "", "."]
    }

    // Checks that UploadClient posts a 20000-byte file and the server stores matching bytes.
    def "client streams a file in one POST"() {
        given:
        server = new UploadServer(uploadDirectory, 0)
        int port = server.start()
        byte[] body = new byte[20000]
        Arrays.fill(body, (byte) 9)
        Path source = uploadDirectory.resolve("source.bin")
        Files.write(source, body)

        when:
        int status = UploadClient.post(source, "127.0.0.1", port)

        then:
        status == 201
        Files.readAllBytes(uploadDirectory.resolve("upload.bin")) == body
    }

    private static int sendRaw(int port, String request) {
        return sendRaw(port, request, new byte[0])
    }

    private static int sendRaw(int port, String headers, byte[] body) {
        Socket socket = new Socket("127.0.0.1", port)
        socket.setSoTimeout(2000)
        try {
            socket.outputStream.write(headers.getBytes(StandardCharsets.US_ASCII))
            if (body.length > 0) {
                socket.outputStream.write(body)
            }
            socket.outputStream.flush()
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(socket.inputStream, StandardCharsets.US_ASCII)
            )
            String statusLine = reader.readLine()
            return Integer.parseInt(statusLine.split(" ")[1])
        } finally {
            socket.close()
        }
    }

    private static int sendShortBody(int port, String headers, byte[] body) {
        Socket socket = new Socket("127.0.0.1", port)
        socket.setSoTimeout(2000)
        try {
            socket.outputStream.write(headers.getBytes(StandardCharsets.US_ASCII))
            socket.outputStream.write(body)
            socket.outputStream.flush()
            socket.shutdownOutput()
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(socket.inputStream, StandardCharsets.US_ASCII)
            )
            String statusLine = reader.readLine()
            return Integer.parseInt(statusLine.split(" ")[1])
        } finally {
            socket.close()
        }
    }

    private boolean uploadDirectoryIsEmpty() {
        Files.list(uploadDirectory).withCloseable { stream ->
            stream.findFirst().empty
        }
    }
}