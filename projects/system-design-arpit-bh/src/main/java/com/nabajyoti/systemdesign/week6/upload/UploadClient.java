package com.nabajyoti.systemdesign.week6.upload;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public final class UploadClient {
    private static final int BUFFER_BYTES = 8192;

    public static int post(Path source, String host, int port) throws IOException {
        long length = Files.size(source);
        try (Socket socket = new Socket(host, port);
             InputStream file = Files.newInputStream(source)) {
            OutputStream out = socket.getOutputStream();
            String headers = "POST /upload HTTP/1.1\r\n"
                    + "Host: " + host + "\r\n"
                    + "Content-Length: " + length + "\r\n"
                    + "Connection: close\r\n"
                    + "\r\n";
            out.write(headers.getBytes(StandardCharsets.US_ASCII));
            byte[] buf = new byte[BUFFER_BYTES];
            int n;
            while ((n = file.read(buf)) >= 0) {
                out.write(buf, 0, n);
            }
            out.flush();
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII)
            );
            String statusLine = reader.readLine();
            return Integer.parseInt(statusLine.split(" ")[1]);
        }
    }
}