import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.muoniumplayer.core.ncm.musicfree.MusicFreeNodeHost;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * MusicFree 插件音源：用 Node 宿主（对齐 MusicFreeDesktop sandbox）跑插件。
 * scriptPath：本地 .js / http(s) URL / plugins.json。
 */
final class MusicFreeAdapter {
    static MusicFreeNodeHost host;
    static String selected = "";
    static final Map<String, String> mediaCache = new ConcurrentHashMap<>();
    static final Map<String, String> sheetCache = new ConcurrentHashMap<>();

    static String text(JsonObject q, String key) {
        return q.has(key) && !q.get(key).isJsonNull() ? q.get(key).getAsString() : "";
    }

    static JsonObject handle(JsonObject q, PeakMuoniumBridge bridge) throws Exception {
        String op = text(q, "op");
        JsonObject out = new JsonObject();

        if (op.equals("account") || op.equals("logout")) {
            out.addProperty("loggedIn", false);
            out.addProperty("message", "MusicFree 使用本地插件，无独立平台账号");
            if (op.equals("logout") && host != null) {
                try { host.close(); } catch (Exception ignored) {}
                host = null;
                selected = "";
                mediaCache.clear();
                sheetCache.clear();
            }
            return out;
        }

        String rawPath = text(q, "scriptPath").trim();
        if (rawPath.isEmpty()) {
            throw new IllegalArgumentException("请填写 MusicFree 插件：本地 .js、http(s) URL 或 plugins.json");
        }

        ensureHost(rawPath);

        if (op.equals("lxStatus") || op.equals("mfStatus")) {
            var st = host.status();
            String platform = st != null && st.isJsonObject() && st.getAsJsonObject().has("platform")
                    ? st.getAsJsonObject().get("platform").getAsString() : host.getPlatform();
            out.addProperty("message", "MusicFree 插件已就绪：" + platform);
            out.addProperty("platform", platform);
            return out;
        }

        if (op.equals("search")) {
            String query = text(q, "query");
            int page = 1;
            if (q.has("page") && q.get("page").isJsonPrimitive()) {
                try { page = Math.max(1, q.get("page").getAsInt()); } catch (Exception ignored) {}
            }
            var result = host.invokeMethod("search",
                    new com.google.gson.JsonPrimitive(query),
                    new com.google.gson.JsonPrimitive(page),
                    new com.google.gson.JsonPrimitive("music"));
            JsonArray rows = new JsonArray();
            if (result != null && result.isJsonObject()) {
                var data = result.getAsJsonObject().get("data");
                if (data != null && data.isJsonArray()) {
                    for (var el : data.getAsJsonArray()) {
                        if (!el.isJsonObject()) continue;
                        var item = el.getAsJsonObject();
                        String id = first(item, "id", "songid", "mid", "songmid");
                        String title = first(item, "title", "name", "songname");
                        if (id.isEmpty() || title.isEmpty()) continue;
                        String mid = first(item, "songmid", "mid");
                        String nativeId = mid.isEmpty() ? id : mid;
                        mediaCache.put(nativeId, item.toString());
                        JsonObject row = new JsonObject();
                        row.addProperty("id", nativeId);
                        row.addProperty("title", title);
                        row.addProperty("artist", artistOf(item));
                        row.addProperty("album", first(item, "album", "albumname"));
                        row.addProperty("cover", first(item, "artwork", "cover", "coverImg"));
                        row.addProperty("source", "musicfree");
                        rows.add(row);
                    }
                }
            }
            out.add("tracks", rows);
            if (rows.size() == 0) out.addProperty("message", "插件返回 0 条结果");
            return out;
        }

        if (op.equals("discover")) {
            out.add("playlists", recommendPlaylists());
            return out;
        }

        if (op.equals("playlist")) {
            String pid = text(q, "playlistId");
            String cached = sheetCache.get(pid);
            if (cached == null) throw new IllegalArgumentException("歌单未缓存，请先打开推荐/榜单");
            JsonObject sheet;
            try {
                var parsed = JsonParser.parseString(cached);
                sheet = parsed.isJsonObject() ? parsed.getAsJsonObject() : new JsonObject();
            } catch (Exception e) {
                sheet = new JsonObject();
            }
            JsonArray rows = new JsonArray();
            if (host != null) {
                var res = host.invokeMethod("getMusicSheetInfo", sheet, new com.google.gson.JsonPrimitive(1));
                if (res != null && res.isJsonObject()) {
                    var list = res.getAsJsonObject().get("musicList");
                    if (list != null && list.isJsonArray()) {
                        for (var el : list.getAsJsonArray()) {
                            if (!el.isJsonObject()) continue;
                            var item = el.getAsJsonObject();
                            String id = first(item, "id", "songid", "mid", "songmid");
                            String title = first(item, "title", "name", "songname");
                            if (id.isEmpty() || title.isEmpty()) continue;
                            String mid = first(item, "songmid", "mid");
                            String nativeId = mid.isEmpty() ? id : mid;
                            mediaCache.put(nativeId, item.toString());
                            JsonObject row = new JsonObject();
                            row.addProperty("id", nativeId);
                            row.addProperty("title", title);
                            row.addProperty("artist", artistOf(item));
                            row.addProperty("album", first(item, "album", "albumname"));
                            row.addProperty("cover", first(item, "artwork", "cover", "coverImg"));
                            row.addProperty("source", "musicfree");
                            rows.add(row);
                        }
                    }
                }
            }
            out.add("tracks", rows);
            return out;
        }

        if (op.equals("resolve")) {
            String trackId = text(q, "trackId");
            JsonObject track = q.has("track") && q.get("track").isJsonObject()
                    ? q.getAsJsonObject("track") : new JsonObject();
            JsonObject media = mediaFor(track, trackId);

            var mediaResult = host.invokeMethod("getMediaSource", media, new com.google.gson.JsonPrimitive("standard"));
            String url = "";
            JsonObject headers = new JsonObject();
            boolean trial = false;
            if (mediaResult != null && mediaResult.isJsonObject()) {
                var mo = mediaResult.getAsJsonObject();
                url = first(mo, "url");
                if (mo.has("headers") && mo.get("headers").isJsonObject())
                    headers = mo.getAsJsonObject("headers").deepCopy();
                if (mo.has("trial") && mo.get("trial").isJsonPrimitive())
                    trial = mo.get("trial").getAsBoolean();
            }
            if (url.isBlank()) throw new IllegalArgumentException("插件未返回可播放 URL");
            if (!url.toLowerCase(Locale.ROOT).startsWith("http"))
                throw new IllegalArgumentException("插件未返回 HTTP 音频地址");

            String format = "mp3";
            String lower = url.toLowerCase(Locale.ROOT);
            if (lower.contains(".flac")) format = "flac";
            else if (lower.contains(".ogg") || lower.contains(".oga")) format = "ogg";
            else if (lower.contains(".wav")) format = "wav";
            else if (lower.contains(".m4a") || lower.contains(".aac")) format = "m4a";

            out.addProperty("url", url);
            out.addProperty("format", format);
            out.addProperty("trial", trial);
            if (headers.size() > 0) out.add("headers", headers);

            String lrc = "";
            String tlyric = "";
            try {
                var lyricResult = host.invokeMethod("getLyric", media);
                if (lyricResult != null && lyricResult.isJsonObject()) {
                    var lo = lyricResult.getAsJsonObject();
                    lrc = first(lo, "rawLrc", "lrc", "lyric");
                    tlyric = first(lo, "translation", "trans");
                    if (lrc.startsWith("http://") || lrc.startsWith("https://")) lrc = fetchText(lrc);
                    if (tlyric.startsWith("http://") || tlyric.startsWith("https://")) tlyric = fetchText(tlyric);
                }
            } catch (Exception ignored) { }
            if (!lrc.isBlank()) out.addProperty("lrc", lrc);
            if (!tlyric.isBlank()) out.addProperty("tlyric", tlyric);
            out.add("lines", new JsonArray());
            return out;
        }

        out.addProperty("message", "MusicFree：填写插件路径/URL 并加载");
        return out;
    }

    private static void ensureHost(String rawPath) throws Exception {
        String identity = rawPath;
        if (host != null && host.isAlive() && identity.equals(selected)) return;
        if (host != null) {
            try { host.close(); } catch (Exception ignored) {}
            host = null;
        }
        try {
            host = MusicFreeNodeHost.start();
            var loaded = host.load(rawPath);
            if (loaded != null && loaded.isJsonObject()) {
                var o = loaded.getAsJsonObject();
                if (o.has("source")) selected = o.get("source").getAsString();
                else selected = rawPath;
            } else {
                selected = rawPath;
            }
            mediaCache.clear();
            sheetCache.clear();
        } catch (Exception e) {
            host = null;
            selected = "";
            throw new IllegalStateException("加载 MusicFree 插件失败：" + e.getMessage(), e);
        }
    }

    private static JsonArray recommendPlaylists() {
        JsonArray out = new JsonArray();
        if (host == null) return out;
        try {
            if (host != null) {
                var res = host.invokeMethod("getRecommendSheetsByTag", new JsonObject(), new com.google.gson.JsonPrimitive(1));
                if (res != null && res.isJsonObject()) {
                    var list = res.getAsJsonObject().get("data");
                    if (list != null && list.isJsonArray()) {
                        for (var el : list.getAsJsonArray()) {
                            if (el.isJsonObject()) out.add(sheetRow(el.getAsJsonObject()));
                        }
                    }
                }
            }
        } catch (Exception ignored) { }
        if (out.size() == 0) {
            try {
                var tops = host.invokeMethod("getTopLists");
                if (tops != null && tops.isJsonArray()) {
                    for (var g : tops.getAsJsonArray()) {
                        if (!g.isJsonObject()) continue;
                        var group = g.getAsJsonObject();
                        var sheets = group.get("data");
                        if (sheets != null && sheets.isJsonArray()) {
                            for (var el : sheets.getAsJsonArray()) {
                                if (el.isJsonObject()) out.add(sheetRow(el.getAsJsonObject()));
                            }
                        } else {
                            out.add(sheetRow(group));
                        }
                    }
                }
            } catch (Exception ignored) { }
        }
        return out;
    }

    private static JsonObject sheetRow(JsonObject sheet) {
        String title = first(sheet, "title", "name", "dissname");
        if (title.isEmpty()) title = "歌单";
        JsonObject row = new JsonObject();
        row.addProperty("id", "mf:" + Integer.toHexString(sheet.toString().hashCode()));
        row.addProperty("title", title);
        row.addProperty("artist", first(sheet, "artist", "creator", "description"));
        row.addProperty("cover", first(sheet, "coverImg", "artwork", "cover", "headPicUrl", "imgurl"));
        row.addProperty("source", "musicfree");
        sheetCache.put(row.get("id").getAsString(), sheet.toString());
        return row;
    }

    private static String first(JsonObject o, String... keys) {
        for (String k : keys) {
            if (o.has(k) && !o.get(k).isJsonNull() && o.get(k).isJsonPrimitive()) {
                String s = o.get(k).getAsString();
                if (!s.isEmpty()) return s;
            }
        }
        return "";
    }

    private static String artistOf(JsonObject item) {
        if (item.has("artist") && item.get("artist").isJsonPrimitive())
            return item.get("artist").getAsString();
        if (item.has("artist") && item.get("artist").isJsonArray()) {
            StringBuilder sb = new StringBuilder();
            for (var el : item.getAsJsonArray("artist")) {
                if (sb.length() > 0) sb.append(", ");
                if (el.isJsonPrimitive()) sb.append(el.getAsString());
                else if (el.isJsonObject()) sb.append(first(el.getAsJsonObject(), "name", "title"));
            }
            return sb.toString();
        }
        if (item.has("artists") && item.get("artists").isJsonArray()) {
            StringBuilder sb = new StringBuilder();
            for (var el : item.getAsJsonArray("artists")) {
                if (sb.length() > 0) sb.append(", ");
                if (el.isJsonPrimitive()) sb.append(el.getAsString());
            }
            return sb.toString();
        }
        return first(item, "singer", "author");
    }

    private static JsonObject mediaFor(JsonObject track, String trackId) {
        String cached = mediaCache.get(trackId);
        if (cached != null) {
            try {
                var raw = JsonParser.parseString(cached);
                if (raw.isJsonObject()) return raw.getAsJsonObject();
            } catch (Exception ignored) {}
        }
        JsonObject media = new JsonObject();
        media.addProperty("id", trackId);
        media.addProperty("songmid", trackId);
        media.addProperty("mid", trackId);
        media.addProperty("title", first(track, "title"));
        media.addProperty("name", first(track, "title"));
        media.addProperty("artist", first(track, "artist"));
        media.addProperty("album", first(track, "album"));
        media.addProperty("platform", host != null ? host.getPlatform() : "musicfree");
        return media;
    }

    private static String fetchText(String url) {
        try {
            HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(8_000);
            conn.setReadTimeout(12_000);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0");
            try (InputStream in = conn.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                return out.toString(StandardCharsets.UTF_8);
            } finally {
                conn.disconnect();
            }
        } catch (Exception e) {
            return "";
        }
    }
}
