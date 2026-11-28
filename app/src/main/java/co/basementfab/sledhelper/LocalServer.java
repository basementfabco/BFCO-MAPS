package co.basementfab.sledhelper;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * A very small web server that only listens on this device itself (127.0.0.1).
 * The Sled Home screen asks it "what is playing?" and sends it play / pause / next.
 * Nothing here is reachable from outside the device.
 */
public final class LocalServer {
    public static final int PORT = 8765;

    /** What the server asks the rest of the app. */
    public interface Api {
        /** trusted = the request came from the Sled Home web address, so it may change things. */
        Reply handle(String path, Map<String, String> query, boolean trusted);
        /** The one web address allowed to use the helper, e.g. https://bfcomaps.netlify.app */
        String allowedOrigin();
    }

    public static final class Reply {
        public final int code;
        public final String type;
        public final byte[] body;
        public Reply(int code, String type, byte[] body) { this.code = code; this.type = type; this.body = body; }
        public static Reply json(String text) { return new Reply(200, "application/json; charset=utf-8", text.getBytes(StandardCharsets.UTF_8)); }
        public static Reply error(int code, String why) { return new Reply(code, "application/json; charset=utf-8", ("{\"ok\":false,\"why\":\"" + esc(why) + "\"}").getBytes(StandardCharsets.UTF_8)); }
    }

    private final Api api;
    private volatile ServerSocket socket;
    private volatile boolean running;

    public LocalServer(Api api) { this.api = api; }

    public synchronized void start() {
        if (running) return;
        running = true;
        Thread t = new Thread(this::acceptLoop, "sled-helper-server");
        t.setDaemon(true);
        t.start();
    }

    public synchronized void stop() {
        running = false;
        try { if (socket != null) socket.close(); } catch (Exception ignored) { }
    }

    private void acceptLoop() {
        while (running) {
            try {
                socket = new ServerSocket(PORT, 16, InetAddress.getByName("127.0.0.1"));
                while (running) {
                    final Socket s = socket.accept();
                    Thread t = new Thread(() -> serve(s), "sled-helper-request");
                    t.setDaemon(true);
                    t.start();
                }
            } catch (Exception e) {
                // port busy or closed: wait a little and try again while we are meant to be running
                try { Thread.sleep(2000); } catch (InterruptedException ignored) { }
            } finally {
                try { if (socket != null) socket.close(); } catch (Exception ignored) { }
            }
        }
    }

    private static final String[] OWN_ADDRESSES = { "https://bfcomaps.com", "https://www.bfcomaps.com" };

    private boolean originAllowed(String origin) {
        if (origin == null) return false;
        String allowed = api.allowedOrigin();
        if (allowed != null && origin.equalsIgnoreCase(allowed.trim())) return true;
        // the product's own address, whatever is typed in the helper's address box
        for (String own : OWN_ADDRESSES) if (origin.equalsIgnoreCase(own)) return true;
        // a copy of Sled Home running on this same device (used when testing)
        return origin.startsWith("http://localhost:") || origin.startsWith("http://127.0.0.1:")
                || origin.equals("http://localhost") || origin.equals("http://127.0.0.1");
    }

    private void serve(Socket s) {
        try {
            s.setSoTimeout(5000);
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.ISO_8859_1));
            String first = in.readLine();
            if (first == null) { s.close(); return; }
            String origin = null;
            String line;
            while ((line = in.readLine()) != null && line.length() > 0) {
                int c = line.indexOf(':');
                if (c > 0 && line.substring(0, c).trim().equalsIgnoreCase("origin")) origin = line.substring(c + 1).trim();
            }
            String[] parts = first.split(" ");
            String method = parts.length > 0 ? parts[0] : "GET";
            String target = parts.length > 1 ? parts[1] : "/";
            String path = target;
            Map<String, String> query = new HashMap<>();
            int q = target.indexOf('?');
            if (q >= 0) {
                path = target.substring(0, q);
                for (String pair : target.substring(q + 1).split("&")) {
                    int eq = pair.indexOf('=');
                    String k = eq >= 0 ? pair.substring(0, eq) : pair;
                    String v = eq >= 0 ? pair.substring(eq + 1) : "";
                    try { query.put(URLDecoder.decode(k, "UTF-8"), URLDecoder.decode(v, "UTF-8")); } catch (Exception ignored) { }
                }
            }
            boolean trusted = originAllowed(origin);
            Reply r;
            if ("OPTIONS".equals(method)) r = new Reply(204, "text/plain", new byte[0]);      // the browser asking permission first
            else if (!"GET".equals(method)) r = Reply.error(405, "only GET is supported");
            else {
                try { r = api.handle(path, query, trusted); }
                catch (Exception e) { r = Reply.error(500, String.valueOf(e.getMessage())); }
                if (r == null) r = Reply.error(404, "unknown request");
            }
            StringBuilder h = new StringBuilder();
            h.append("HTTP/1.1 ").append(r.code).append(r.code == 200 ? " OK" : (r.code == 204 ? " No Content" : " Error")).append("\r\n");
            h.append("Content-Type: ").append(r.type).append("\r\n");
            h.append("Content-Length: ").append(r.body.length).append("\r\n");
            h.append("Cache-Control: no-store\r\n");
            h.append("Connection: close\r\n");
            if (trusted) {
                h.append("Access-Control-Allow-Origin: ").append(origin).append("\r\n");
                h.append("Vary: Origin\r\n");
                h.append("Access-Control-Allow-Methods: GET, OPTIONS\r\n");
                h.append("Access-Control-Allow-Headers: *\r\n");
                h.append("Access-Control-Allow-Private-Network: true\r\n");
                h.append("Access-Control-Max-Age: 600\r\n");
            }
            h.append("\r\n");
            OutputStream out = s.getOutputStream();
            out.write(h.toString().getBytes(StandardCharsets.ISO_8859_1));
            out.write(r.body);
            out.flush();
        } catch (Exception ignored) {
        } finally {
            try { s.close(); } catch (Exception ignored) { }
        }
    }

    /** Makes text safe to put inside a JSON string. */
    public static String esc(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') b.append('\\').append(c);
            else if (c == '\n') b.append("\\n");
            else if (c == '\r') b.append("\\r");
            else if (c == '\t') b.append("\\t");
            else if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
            else b.append(c);
        }
        return b.toString();
    }
}
