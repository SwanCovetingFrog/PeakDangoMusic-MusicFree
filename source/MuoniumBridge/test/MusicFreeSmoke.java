import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.muoniumplayer.core.ncm.musicfree.MusicFreeRuntime;

import java.nio.file.Files;
import java.nio.file.Path;

/** 独立验证：加载 MusicFree 插件并调用 search。 */
public final class MusicFreeSmoke {
    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            System.err.println("usage: MusicFreeSmoke <plugin.js> [query]");
            System.exit(2);
        }
        Path file = Path.of(args[0]);
        String query = args.length > 1 ? args[1] : "hello";
        System.out.println("Loading: " + file);
        long t0 = System.currentTimeMillis();
        MusicFreeRuntime rt = MusicFreeRuntime.start(file);
        System.out.println("Ready platform=" + rt.getPlatform() + " in " + (System.currentTimeMillis() - t0) + "ms");
        System.out.println("has search=" + rt.hasMethod("search")
                + " getMediaSource=" + rt.hasMethod("getMediaSource")
                + " getLyric=" + rt.hasMethod("getLyric"));

        long t1 = System.currentTimeMillis();
        JsonElement result = rt.call("search",
                new com.google.gson.JsonPrimitive(query),
                new com.google.gson.JsonPrimitive(1),
                new com.google.gson.JsonPrimitive("music"));
        System.out.println("search in " + (System.currentTimeMillis() - t1) + "ms");
        System.out.println("search result: " + (result == null ? "null" : result.toString().substring(0, Math.min(800, result.toString().length()))));

        if (result != null && result.isJsonObject()) {
            JsonObject obj = result.getAsJsonObject();
            JsonElement data = obj.get("data");
            int n = data != null && data.isJsonArray() ? data.getAsJsonArray().size() : 0;
            System.out.println("tracks=" + n);
            if (n > 0) {
                JsonElement first = data.getAsJsonArray().get(0);
                System.out.println("first=" + first);
                // try resolve
                JsonElement media = first;
                long t2 = System.currentTimeMillis();
                JsonElement urlRes = rt.call("getMediaSource", media, new com.google.gson.JsonPrimitive("standard"));
                System.out.println("getMediaSource in " + (System.currentTimeMillis() - t2) + "ms => " + urlRes);
                long t3 = System.currentTimeMillis();
                JsonElement lyric = rt.call("getLyric", media);
                System.out.println("getLyric in " + (System.currentTimeMillis() - t3) + "ms => "
                        + (lyric == null ? "null" : lyric.toString().substring(0, Math.min(400, lyric.toString().length()))));
            }
        }
        rt.shutdown();
        System.out.println("SMOKE DONE");
    }
}
