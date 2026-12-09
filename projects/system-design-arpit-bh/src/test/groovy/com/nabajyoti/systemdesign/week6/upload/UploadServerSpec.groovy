package com.nabajyoti.systemdesign.week6.upload


import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Path

class UploadServerSpec extends Specification {
    @TempDir
    Path uploadDirectory;

    // checks that start listens on 127.0.0.1 and close makes a later connection fail
    def "listens on loopback and refuses connections after close"() {
        given:
        def server = new UploadServer(uploadDirectory, 0)

        when:
        int port = server.start()
        def socket = new Socket("127.0.0.1", port)
        socket.close()

        then:
        port > 0

        when:
        server.close()
        new Socket("127.0.0.1", port)

        then:
        thrown(IOException)
    }
}
