package com.nabajyoti.systemdesign.week6.upload;

import java.nio.file.Files;
import java.nio.file.Path;

public final class UploadMain {
    public static void main(String[] args) throws Exception{
        Path uploadDirectory = Path.of(args[0]);
        Path source = Path.of(args[1]);
        Files.createDirectories(uploadDirectory);
        try(UploadServer server = new UploadServer(uploadDirectory, 0)) {
            int port = server.start();
            int status = UploadClient.post(source, "127.0.0.1", port);
            System.out.println(status);
        }
    }
}
