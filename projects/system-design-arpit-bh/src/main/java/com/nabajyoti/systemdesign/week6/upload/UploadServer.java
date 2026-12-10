package com.nabajyoti.systemdesign.week6.upload;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Objects;

public class UploadServer implements AutoCloseable{
    private static final int BUFFER_BYTES = 8192;

    private final Path uploadDirectory;
    private final int port;
    private ServerSocket serverSocket;
    private Thread acceptThread;

    public UploadServer(Path uploadDirectory, int port) {
        this.uploadDirectory = Objects.requireNonNull(uploadDirectory, "uploadDirectory");
        this.port = port;
    }

    public int start() throws IOException {
        serverSocket = new ServerSocket(port, 50, InetAddress.getByName("127.0.0.1"));
        acceptThread = new Thread(this::acceptLoop, "upload-accept");
        acceptThread.setDaemon(true);
        acceptThread.start();
        return serverSocket.getLocalPort();
    }


    @Override
    public void close() throws Exception {
        ServerSocket listening = serverSocket;
        serverSocket = null;
        if(listening != null) {
            listening.close();
        }
        if(acceptThread != null) {
            try {
                acceptThread.join(1000);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            acceptThread = null;
        }
    }

    private void acceptLoop() {
        while(true) {
            ServerSocket listening = serverSocket;
            if(listening == null || listening.isClosed()) {
                return;
            }
            try {
                Socket client = listening.accept();
                handleConnection(client);
            } catch (IOException closed) {
                return;
            }
        }
    }

    private void handleConnection(Socket client) {
        try (client) {
            InputStream in = client.getInputStream();
            OutputStream out = client.getOutputStream();
            ParsedRequest request = readRequest(in);
            if (request == null) {
                writeStatus(out, 400, "Bad Request", null);
                return;
            }
            if (!"POST".equals(request.method())) {
                writeStatus(out, 405, "Method Not Allowed", "POST");
                return;
            }
            if (!"/upload".equals(request.path())) {
                writeStatus(out, 404, "Not Found", null);
                return;
            }
            if (request.contentLength() == null) {
                writeStatus(out, 400, "Bad Request", null);
                return;
            }
            String fileName = storedFileName(request.fileName());
            if (fileName == null) {
                writeStatus(out, 400, "Bad Request", null);
                return;
            }
            if (!storeBody(in, request, fileName)) {
                writeStatus(out, 400, "Bad Request", null);
                return;
            }
            writeStatus(out, 201, "Created", null);
        } catch (IOException ignored) {
        }
    }

    private boolean storeBody(InputStream in, ParsedRequest request, String fileName) throws IOException {
        Path destination = uploadDirectory.resolve(fileName);
        Path partial = uploadDirectory.resolve(fileName + ".partial");
        Files.deleteIfExists(partial);
        long remaining = request.contentLength();
        try (OutputStream file = Files.newOutputStream(partial)) {
            remaining -= writeLimited(file, request.leftover(), remaining);
            byte[] buf = new byte[BUFFER_BYTES];
            while (remaining > 0) {
                int n = in.read(buf, 0, (int) Math.min(buf.length, remaining));
                if (n < 0) {
                    Files.deleteIfExists(partial);
                    return false;
                }
                file.write(buf, 0, n);
                remaining -= n;
            }
        }
        Files.move(partial, destination, StandardCopyOption.REPLACE_EXISTING);
        return true;
    }

    private static String storedFileName(String fileName) {
        if (fileName == null) {
            return "upload.bin";
        }
        if (fileName.isEmpty() || ".".equals(fileName) || "..".equals(fileName)) {
            return null;
        }
        if (fileName.contains("/") || fileName.contains("\\")) {
            return null;
        }
        return fileName;
    }

    private static long writeLimited(OutputStream file, byte[] data, long remaining) throws IOException {
        int n = (int) Math.min(data.length, remaining);
        if (n > 0) {
            file.write(data, 0, n);
        }
        return n;
    }

    private record ParsedRequest(
            String method,
            String path,
            Long contentLength,
            String fileName,
            byte[] leftover
    ) {

    }

    private static ParsedRequest readRequest(InputStream in) throws IOException {
        HeaderBlock headers = readHeaders(in);
        if (headers == null) {
            return null;
        }
        String headerText = new String(headers.bytes, StandardCharsets.US_ASCII);
        String[] lines = headerText.split("\r\n", -1);
        if (lines.length == 0) {
            return null;
        }
        String[] requestLine = lines[0].split(" ");
        if (requestLine.length < 2) {
            return null;
        }
        String method = requestLine[0];
        String path = requestLine[1];
        Long contentLength = null;
        boolean sawContentLength = false;
        String fileName = null;
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i];
            if (line.isEmpty()) {
                continue;
            }
            int colon = line.indexOf(':');
            if (colon <= 0) {
                return null;
            }
            String name = line.substring(0, colon).trim();
            String value = line.substring(colon + 1).trim();
            if (name.equalsIgnoreCase("Content-Length")) {
                sawContentLength = true;
                try {
                    long parsed = Long.parseLong(value);
                    if (parsed < 0) {
                        return null;
                    }
                    contentLength = parsed;
                } catch (NumberFormatException bad) {
                    return null;
                }
            } else if (name.equalsIgnoreCase("X-Filename")) {
                fileName = value;
            }
        }
        return new ParsedRequest(
                method,
                path,
                sawContentLength ? contentLength : null,
                fileName,
                headers.leftover
        );
    }

    private static final class HeaderBlock {
        private final byte[] bytes;
        private final byte[] leftover;

        private HeaderBlock(byte[] bytes, byte[] leftover) {
            this.bytes = bytes;
            this.leftover = leftover;
        }
    }

    private static HeaderBlock readHeaders(InputStream in) throws IOException {
        byte[] buf = new byte[BUFFER_BYTES];
        int filled = 0;
        while (filled < buf.length) {
            int n = in.read(buf, filled, buf.length - filled);
            if (n < 0) {
                return null;
            }
            filled += n;
            int headerEnd = indexOfHeaderEnd(buf, filled);
            if (headerEnd >= 0) {
                byte[] headerBytes = Arrays.copyOf(buf, headerEnd);
                byte[] leftover = Arrays.copyOfRange(buf, headerEnd + 4, filled);
                return new HeaderBlock(headerBytes, leftover);
            }
        }
        return null;
    }

    private static int indexOfHeaderEnd(byte[] buf, int length) {
        for (int i = 0; i + 3 < length; i++) {
            if (buf[i] == '\r' && buf[i + 1] == '\n' && buf[i + 2] == '\r' && buf[i + 3] == '\n') {
                return i;
            }
        }
        return -1;
    }

    private static void writeStatus(OutputStream out, int status, String reason, String allow) throws IOException {
        StringBuilder response = new StringBuilder();
        response.append("HTTP/1.1 ").append(status).append(' ').append(reason).append("\r\n");
        if (allow != null) {
            response.append("Allow: ").append(allow).append("\r\n");
        }
        response.append("Content-Length: 0\r\n");
        response.append("Connection: close\r\n");
        response.append("\r\n");
        out.write(response.toString().getBytes(StandardCharsets.US_ASCII));
        out.flush();
    }


}
