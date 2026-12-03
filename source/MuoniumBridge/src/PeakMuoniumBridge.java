import com.google.gson.*;
import com.google.zxing.*;
import com.google.zxing.qrcode.QRCodeWriter;
import com.muoniumplayer.core.music.source.MuMusicApi;
import com.muoniumplayer.core.music.source.QrCode;
import com.muoniumplayer.core.music.source.Track;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;

/**
 * PEAK 精简桥：只服务 MusicFree 插件音源。
 * 原生网易云/QQ/酷狗/聚合登录与曲库已从 handle 移除；
 * 保留少量字段/方法以免未删除的 Adapter 源文件编译失败。
 */
public final class PeakMuoniumBridge {
    static final int SEARCH_PAGE_SIZE = 30;
    final Gson gson = new Gson();
    // 以下仅供尚未删除的 Adapter 编译引用，handle 不再走原生路径
    final MuMusicApi api = new MuMusicApi();
    final Map<String, QrCode> qr = new HashMap<>();
    final Map<String, Track> tracks = new LinkedHashMap<>();

    public static void main(String[] args) throws Exception {
        if (args.length != 1) return;
        long parent = Long.parseLong(args[0]);
        Thread watch = new Thread(() -> {
            while (ProcessHandle.of(parent).map(ProcessHandle::isAlive).orElse(false)) {
                try { Thread.sleep(1000); } catch (Exception ignored) {}
            }
            System.exit(0);
        });
        watch.setDaemon(true);
        watch.start();
        var bridge = new PeakMuoniumBridge();
        try (var input = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
             var output = new PrintWriter(new OutputStreamWriter(System.out, StandardCharsets.UTF_8), true)) {
            String line;
            while ((line = readBounded(input)) != null) {
                JsonObject response = new JsonObject();
                try {
                    var request = JsonParser.parseString(line).getAsJsonObject();
                    response.add("id", request.get("id"));
                    response.add("data", bridge.handle(request));
                    response.addProperty("ok", true);
                } catch (Exception e) {
                    response.addProperty("ok", false);
                    Throwable root = e;
                    while (root.getCause() != null && root.getCause() != root) root = root.getCause();
                    String detail = root.getMessage() == null ? root.getClass().getSimpleName() : root.getMessage();
                    if (detail.isBlank()) detail = e.getClass().getSimpleName();
                    response.addProperty("error", "请求失败：" + detail);
                    if (root != e) response.addProperty("errorDetail", e.getClass().getSimpleName() + ": " + e.getMessage());
                }
                output.println(bridge.gson.toJson(response));
            }
        }
    }

    static String readBounded(java.io.Reader in) throws IOException {
        StringBuilder s = new StringBuilder();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') break;
            if (s.length() >= 262144) throw new IOException("request too large");
            s.append((char) c);
        }
        return c == -1 && s.length() == 0 ? null : s.toString();
    }

    String text(JsonObject q, String k) {
        return q.has(k) && !q.get(k).isJsonNull() ? q.get(k).getAsString() : "";
    }

    static String qrImage(String content) throws Exception {
        var matrix = new QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 280, 280, Map.of(EncodeHintType.MARGIN, 4));
        var image = new BufferedImage(280, 280, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < 280; y++) for (int x = 0; x < 280; x++) image.setRGB(x, y, matrix.get(x, y) ? 0 : 0xffffff);
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(image, "png", bytes);
        return Base64.getEncoder().encodeToString(bytes.toByteArray());
    }

    JsonObject handle(JsonObject q) throws Exception {
        String op = text(q, "op");
        String platform = text(q, "source");
        if (platform.equals("musicfree") || platform.equals("lx-native")) {
            return MusicFreeAdapter.handle(q, this);
        }
        if (op.equals("hello")) {
            var h = new JsonObject();
            h.addProperty("protocol", 1);
            return h;
        }
        if (op.equals("restore") || op.equals("account") || op.equals("logout")) {
            var o = new JsonObject();
            o.addProperty("loggedIn", false);
            o.addProperty("message", "精简版仅支持 MusicFree 插件");
            return o;
        }
        if (op.equals("comments")) {
            var o = new JsonObject();
            o.add("data", new JsonArray());
            return o;
        }
        throw new IllegalArgumentException("已精简：仅支持 MusicFree 插件（source=musicfree）");
    }
}
