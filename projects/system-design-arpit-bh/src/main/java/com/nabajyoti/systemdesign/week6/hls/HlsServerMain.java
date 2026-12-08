package com.nabajyoti.systemdesign.week6.hls;

import java.io.IOException;
import java.nio.file.Path;

public final class HlsServerMain {
    private HlsServerMain() {
    }

    public static void main(String[] args) throws Exception {
        HlsServer server = createAndStart(args);
        System.out.println("Serving HLS at http://127.0.0.1:" + server.getBoundPort() + "/index.m3u8");
        Thread.currentThread().join();
    }

    static HlsServer createAndStart(String[] args) throws IOException {
        if (args == null || args.length != 2) {
            throw new IllegalArgumentException("Usage: HlsServerMain <mediaDirectory> <port>");
        }

        Path mediaDirectory = Path.of(args[0]);
        int port = Integer.parseInt(args[1]);
        HlsServer server = new HlsServer(mediaDirectory, port);
        server.start();
        return server;
    }
}