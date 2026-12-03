package com.muoniumplayer.core.ncm.musicfree;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 用本机 Node 运行 MusicFree 插件（与 MusicFreeDesktop 同一套 sandbox 思路）。
 * 脚本：Muonium/MusicFreeHost/host.js（随 jar 打进 resources）。
 */
public final class MusicFreeNodeHost implements AutoCloseable {
    private static final Gson GSON = new Gson();
    private static final long CALL_TIMEOUT_MS = 30_000L;

    private final Process process;
    private final PrintWriter stdin;
    private final AtomicLong seq = new AtomicLong();
    private final Map<Long, Pending> pending = new ConcurrentHashMap<>();
    private volatile String platform = "";
    private volatile String source = "";
    private volatile boolean alive = true;

    private static final class Pending {
        final java.util.concurrent.CompletableFuture<JsonElement> future = new java.util.concurrent.CompletableFuture<>();
    }

    private MusicFreeNodeHost(Process process, PrintWriter stdin) {
        this.process = process;
        this.stdin = stdin;
    }

    /** 定位 host.js：优先 jar 旁，其次 resources 解压路径 */
    static Path hostScript() throws Exception {
        Path[] candidates = new Path[] {
                Path.of("Muonium", "MusicFreeHost", "host.js"),
                Path.of("PeakDangoMusic", "Muonium", "MusicFreeHost", "host.js"),
                Path.of("MusicFreeHost", "host.js"),
                Path.of(System.getProperty("peak.mf.host", "")),
        };
        for (Path p : candidates) {
            if (p != null && !p.toString().isEmpty() && Files.isRegularFile(p)) return p;
        }
        // 从 classpath resources 提取
        try (var in = MusicFreeNodeHost.class.getResourceAsStream("/muonium/MusicFreeHost/host.js")) {
            if (in != null) {
                Path tmp = Path.of(System.getProperty("java.io.tmpdir"), "peak-musicfree-host.js");
                Files.write(tmp, in.readAllBytes());
                return tmp;
            }
        }
        throw new IllegalStateException("找不到 MusicFreeHost/host.js");
    }

    static String findNode() {
        String[] names = { "node", "node.exe" };
        // PATH
        String path = System.getenv("PATH");
        if (path != null) {
            for (String dir : path.split(java.io.File.pathSeparator)) {
                for (String n : names) {
                    Path p = Path.of(dir, n);
                    if (Files.isExecutable(p) || Files.isRegularFile(p)) return p.toString();
                }
            }
        }
        String[] known = {
                "C:/Program Files/nodejs/node.exe",
                "C:/Program Files (x86)/nodejs/node.exe",
                System.getenv("LOCALAPPDATA") + "/Programs/nodejs/node.exe",
        };
        for (String k : known) {
            if (k != null && Files.isRegularFile(Path.of(k))) return k;
        }
        return null;
    }

    public static MusicFreeNodeHost start() throws Exception {
        String node = findNode();
        if (node == null) {
            throw new IllegalStateException("未找到 node.exe（需要 Node.js 18+ 才能运行 MusicFree 插件）");
        }
        Path host = hostScript();
        ProcessBuilder pb = new ProcessBuilder(
                node, "--no-warnings", host.toAbsolutePath().toString());
        pb.redirectError(ProcessBuilder.Redirect.INHERIT);
        pb.directory(host.getParent().toFile());
        Process p = pb.start();
        PrintWriter out = new PrintWriter(new OutputStreamWriter(p.getOutputStream(), StandardCharsets.UTF_8), true);
        MusicFreeNodeHost h = new MusicFreeNodeHost(p, out);
        BufferedReader in = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));
        Thread t = new Thread(() -> {
            try {
                String line;
                while ((line = in.readLine()) != null) {
                    h.onLine(line);
                }
            } catch (Exception ignored) {
            } finally {
                h.alive = false;
                h.pending.forEach((id, pr) ->
                        pr.future.completeExceptionally(new IllegalStateException("MusicFree host 已退出")));
                h.pending.clear();
            }
        }, "MusicFree-Node-Reader");
        t.setDaemon(true);
        t.start();
        // 等 ready
        long deadline = System.currentTimeMillis() + 8000;
        while (System.currentTimeMillis() < deadline && !h.ready) {
            Thread.sleep(50);
        }
        if (!h.ready) throw new IllegalStateException("MusicFree Node 宿主启动超时");
        return h;
    }

    private volatile boolean ready;

    private void onLine(String line) {
        try {
            JsonObject msg = JsonParser.parseString(line).getAsJsonObject();
            if (msg.has("ready") && msg.get("ready").getAsBoolean()) {
                ready = true;
                return;
            }
            if (!msg.has("id") || msg.get("id").isJsonNull()) return;
            long id = msg.get("id").getAsLong();
            Pending pr = pending.remove(id);
            if (pr == null) return;
            if (msg.has("ok") && msg.get("ok").getAsBoolean()) {
                JsonElement data = msg.get("data");
                pr.future.complete(data);
            } else {
                String err = msg.has("error") ? msg.get("error").getAsString() : "unknown";
                pr.future.completeExceptionally(new IllegalStateException(err));
            }
        } catch (Exception e) {
            // ignore malformed
        }
    }

    public boolean isAlive() {
        return alive && process.isAlive();
    }

    public String getPlatform() { return platform; }
    public String getSource() { return source; }

    public JsonElement call(String op, JsonObject payload) throws Exception {
        if (!isAlive()) throw new IllegalStateException("MusicFree host 已退出");
        long id = seq.incrementAndGet();
        Pending pr = new Pending();
        pending.put(id, pr);
        JsonObject req = payload != null ? payload.deepCopy() : new JsonObject();
        req.addProperty("id", id);
        req.addProperty("op", op);
        // Windows 管道编码易把 UTF-8 读成 GBK；整包 Base64 避免乱码
        String json = GSON.toJson(req);
        String line = java.util.Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
        synchronized (stdin) {
            stdin.println(line);
            stdin.flush();
        }
        try {
            JsonElement result = pr.future.get(CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS);
            if (result != null && result.isJsonObject()) {
                JsonObject o = result.getAsJsonObject();
                if (o.has("platform")) platform = o.get("platform").getAsString();
                if (o.has("source")) source = o.get("source").getAsString();
            }
            return result;
        } catch (java.util.concurrent.TimeoutException e) {
            pending.remove(id);
            throw new IllegalStateException("插件调用超时: " + op);
        } catch (java.util.concurrent.ExecutionException e) {
            Throwable c = e.getCause() != null ? e.getCause() : e;
            throw new IllegalStateException(c.getMessage() == null ? c.toString() : c.getMessage(), c);
        }
    }

    public JsonElement load(String pathOrUrl) throws Exception {
        JsonObject p = new JsonObject();
        p.addProperty("path", pathOrUrl);
        return call("load", p);
    }

    public JsonElement loadCode(String code, String origin) throws Exception {
        JsonObject p = new JsonObject();
        p.addProperty("code", code);
        p.addProperty("source", origin);
        return call("load", p);
    }

    public JsonElement status() throws Exception {
        return call("status", new JsonObject());
    }

    /** 调用插件方法（host.js：非 load/status 时读 msg.method + msg.args） */
    public JsonElement invokeMethod(String method, JsonElement... args) throws Exception {
        JsonObject p = new JsonObject();
        p.addProperty("method", method);
        com.google.gson.JsonArray arr = new com.google.gson.JsonArray();
        if (args != null) for (JsonElement a : args) arr.add(a == null ? com.google.gson.JsonNull.INSTANCE : a);
        p.add("args", arr);
        return call("call", p);
    }

    @Override
    public void close() {
        alive = false;
        try {
            synchronized (stdin) {
                stdin.close();
            }
        } catch (Exception ignored) { }
        try {
            process.destroy();
        } catch (Exception ignored) { }
    }
}
