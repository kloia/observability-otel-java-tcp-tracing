package com.example.demo;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/** Baglanti basina bir thread. Mesaj formati (satir): COMPONENT|operation|payload */
final class TcpServer {

    private final ServerSocket serverSocket;

    TcpServer(int port) throws IOException {
        this.serverSocket = new ServerSocket(port);
    }

    void start() {
        Thread acceptor = new Thread(() -> {
            while (true) {
                try {
                    Socket socket = serverSocket.accept();
                    new Thread(() -> serve(socket), "tcp-conn-" + socket.getPort()).start();
                } catch (IOException e) {
                    System.err.println("accept hatasi: " + e);
                    return;
                }
            }
        }, "tcp-acceptor");
        acceptor.start();
    }

    private void serve(Socket socket) {
        try (socket;
             var in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
             var out = new PrintWriter(socket.getOutputStream(), true, StandardCharsets.UTF_8)) {
            String line;
            while ((line = in.readLine()) != null) {
                out.println(handle(line));
            }
        } catch (IOException e) {
            System.err.println("baglanti koptu: " + e.getMessage());
        }
    }

    private String handle(String line) {
        String[] parts = line.split("\\|", 3);
        if (parts.length < 3) {
            return "ERR|format: COMPONENT|operation|payload";
        }
        try {
            return "OK|" + ComponentCaller.call(parts[0], parts[1], parts[2]);
        } catch (Exception e) {
            return "ERR|" + e.getMessage();
        }
    }
}
