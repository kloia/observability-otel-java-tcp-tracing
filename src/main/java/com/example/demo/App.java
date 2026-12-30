package com.example.demo;

import com.example.demo.components.AllComponents;

/**
 * Kullanim: [all|server|client] [saniye]
 * all: server ve yuk ureten client ayni JVM'de (varsayilan). saniye=0 veya bos: durdurulana kadar.
 */
public final class App {
    public static void main(String[] args) throws Exception {
        String role = args.length > 0 ? args[0] : "all";
        int seconds = args.length > 1 ? Integer.parseInt(args[1]) : 0;
        int port = Integer.getInteger("app.port", 9000);
        String host = System.getProperty("app.host", "localhost");

        if (!role.equals("client")) {
            Telemetry.start(); // ilk istekten once
            AllComponents.registerAll();
            new TcpServer(port).start();
            System.out.println("TCP server hazir, port=" + port);
        }
        if (!role.equals("server")) {
            LoadClient.run(host, port, 5, seconds);
            if (role.equals("all")) {
                Thread.sleep(500);
                System.exit(0);
            }
        }
    }
}
