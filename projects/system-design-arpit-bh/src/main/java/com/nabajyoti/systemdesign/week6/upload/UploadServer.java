package com.nabajyoti.systemdesign.week6.upload;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.file.Path;
import java.util.Objects;

public class UploadServer implements AutoCloseable{
    private final Path uploadDirectory;
    private final int port;
    private ServerSocket serverSocket;

    public UploadServer(Path uploadDirectory, int port) {
        this.uploadDirectory = Objects.requireNonNull(uploadDirectory, "uploadDirectory");
        this.port = port;
    }

    public int start() throws IOException {
        serverSocket = new ServerSocket(port, 50, InetAddress.getByName("127.0.0.1"));
        return serverSocket.getLocalPort();
    }


    @Override
    public void close() throws Exception {
        if(serverSocket != null) {
            serverSocket.close();
            serverSocket = null;
        }
    }
}
