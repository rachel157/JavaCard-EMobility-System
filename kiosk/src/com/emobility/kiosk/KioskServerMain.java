package com.emobility.kiosk;

import com.emobility.kiosk.api.KioskApiHandler;
import com.emobility.kiosk.client.EMobilityCardClient;
import com.emobility.kiosk.store.StationStore;
import com.emobility.kiosk.transport.JCardSimTransport;
import com.emobility.kiosk.transport.PcscCardTransport;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * Offline HTTP Kiosk Server built strictly on JDK 8 standard library + jCardSim/PC-SC.
 */
public class KioskServerMain {
    public static HttpServer startServer(int port, Path webDir, Path storePath) throws IOException {
        Path normalizedWebRoot = webDir.toAbsolutePath().normalize();
        StationStore store = new StationStore(storePath);
        JCardSimTransport simTransport = new JCardSimTransport();
        PcscCardTransport pcscTransport = new PcscCardTransport();
        EMobilityCardClient client = new EMobilityCardClient(simTransport, store);

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        server.createContext("/api/", new KioskApiHandler(simTransport, pcscTransport, client, store));
        server.createContext("/", new StaticFileHandler(normalizedWebRoot));
        server.setExecutor(Executors.newFixedThreadPool(4, new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "kiosk-http-worker");
                t.setDaemon(true);
                return t;
            }
        }));
        server.start();
        return server;
    }

    public static void main(String[] args) throws Exception {
        int port = 8080;
        Path webDir = Paths.get("kiosk/web");
        Path storePath = Paths.get("data/station-store.json");

        for (String arg : args) {
            if (arg.startsWith("--port=")) {
                port = Integer.parseInt(arg.substring("--port=".length()));
            } else if (arg.startsWith("--web-dir=")) {
                webDir = Paths.get(arg.substring("--web-dir=".length()));
            } else if (arg.startsWith("--store=")) {
                storePath = Paths.get(arg.substring("--store=".length()));
            }
        }

        HttpServer server = startServer(port, webDir, storePath);
        int actualPort = server.getAddress().getPort();
        System.out.println("==================================================================");
        System.out.println("  JavaCard E-Mobility Kiosk Server READY (100% Offline)");
        System.out.println("  URL: http://localhost:" + actualPort);
        System.out.println("  Web assets : " + webDir.toAbsolutePath().normalize());
        System.out.println("  Station DB : " + storePath.toAbsolutePath().normalize());
        System.out.println("  Press Ctrl+C to stop.");
        System.out.println("==================================================================");
    }

    private static final class StaticFileHandler implements HttpHandler {
        private final Path webRoot;

        StaticFileHandler(Path webRoot) {
            this.webRoot = webRoot;
        }

        @Override
        public void handle(HttpExchange ex) throws IOException {
            if (!"GET".equalsIgnoreCase(ex.getRequestMethod())) {
                sendError(ex, 405, "Method Not Allowed");
                return;
            }
            String rawPath = ex.getRequestURI().getRawPath();
            if (rawPath == null || rawPath.contains("..") || rawPath.contains("\\")) {
                sendError(ex, 403, "Forbidden");
                return;
            }
            String rel = rawPath.equals("/") ? "index.html" : rawPath.substring(1);
            Path target = webRoot.resolve(rel).normalize();
            if (!target.startsWith(webRoot)) {
                sendError(ex, 403, "Forbidden");
                return;
            }
            if (!Files.exists(target) || Files.isDirectory(target)) {
                sendError(ex, 404, "Not Found");
                return;
            }
            byte[] content = Files.readAllBytes(target);
            ex.getResponseHeaders().set("Content-Type", contentTypeFor(target.getFileName().toString()));
            ex.getResponseHeaders().set("Cache-Control", "no-store");
            ex.sendResponseHeaders(200, content.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(content);
            }
        }

        private static String contentTypeFor(String name) {
            String lower = name.toLowerCase();
            if (lower.endsWith(".html")) return "text/html; charset=UTF-8";
            if (lower.endsWith(".css")) return "text/css; charset=UTF-8";
            if (lower.endsWith(".js")) return "application/javascript; charset=UTF-8";
            if (lower.endsWith(".svg")) return "image/svg+xml";
            if (lower.endsWith(".png")) return "image/png";
            if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
            return "application/octet-stream";
        }

        private static void sendError(HttpExchange ex, int code, String msg) throws IOException {
            byte[] b = msg.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().set("Content-Type", "text/plain; charset=UTF-8");
            ex.sendResponseHeaders(code, b.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(b);
            }
        }
    }
}
